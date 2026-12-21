# 微服务验收演示脚本（菜单）
# 用法：双击或在 PowerShell 执行  .\演示.cmd
#       或直接指定动作： .\演示.cmd Docker / 熔断 / MQ积压 / 检查
# 说明：脚本会把每条真实执行的命令打印出来（PS ...> ...），再调用真实的
#       docker compose / RabbitMQ / MySQL / HTTP 接口，没有任何伪造输出。
param(
  [Parameter(Position = 0)]
  [string]$Action = ''
)

$ErrorActionPreference = 'Continue'
$script:Base = 'http://localhost:8080'
$script:Token = $null

# 切回仓库根目录，保证在任意位置运行或双击启动都能找到 compose.yaml
$script:RootDir = Split-Path -Parent $PSScriptRoot
if ($script:RootDir) { Set-Location $script:RootDir }

# 终端使用 UTF-8，保证中文接口返回与数据库中文正常显示
try { & chcp.com 65001 | Out-Null } catch {}
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8

function Write-Cmd([string]$text) {
  Write-Host ""
  Write-Host ("PS " + (Get-Location).Path + "> " + $text) -ForegroundColor Cyan
}

function Write-Info([string]$text) { Write-Host $text -ForegroundColor DarkGray }
function Write-Ok([string]$text) { Write-Host $text -ForegroundColor Green }
function Write-Warn2([string]$text) { Write-Host $text -ForegroundColor Yellow }

function Wait-Healthy([string]$Service, [int]$TimeoutSec = 120) {
  $deadline = (Get-Date).AddSeconds($TimeoutSec)
  do {
    $st = (docker compose ps --format '{{.Status}}' $Service 2>$null | Out-String).Trim()
    if ($st -match 'healthy') { return $true }
    Start-Sleep -Seconds 2
  } while ((Get-Date) -lt $deadline)
  return $false
}

function Invoke-Login {
  if ($script:Token) { return }
  $body = '{"username":"admin","password":"admin123"}'
  Write-Cmd ("POST " + $script:Base + "/api/auth/login  " + $body)
  $login = Invoke-RestMethod -Method Post -Uri ($script:Base + '/api/auth/login') -ContentType 'application/json' -Body $body
  $script:Token = $login.token
  Write-Ok "登录成功，已取得管理员 JWT Token"
}

function Invoke-Api {
  param(
    [string]$Method,
    [string]$Path,
    [string]$Body = $null,
    [switch]$StatusOnly
  )
  Invoke-Login
  $url = $script:Base + $Path
  if ($Body) { Write-Cmd ($Method + " " + $url + "  " + $Body) }
  else       { Write-Cmd ($Method + " " + $url) }
  $headers = @{ Authorization = "Bearer $($script:Token)" }
  try {
    if ($Body) {
      $r = Invoke-WebRequest -Method $Method -Uri $url -Headers $headers -ContentType 'application/json' -Body $Body -UseBasicParsing
    } else {
      $r = Invoke-WebRequest -Method $Method -Uri $url -Headers $headers -UseBasicParsing
    }
    Write-Host ("HTTP " + [int]$r.StatusCode) -ForegroundColor Green
    if (-not $StatusOnly -and $r.Content) {
      $txt = [System.Text.Encoding]::UTF8.GetString($r.RawContentStream.ToArray())
      if ($txt.Length -gt 500) { $txt = $txt.Substring(0, 500) + ' ...' }
      Write-Host $txt
    }
    return $r
  } catch {
    $resp = $_.Exception.Response
    if ($resp) {
      Write-Host ("HTTP " + [int]$resp.StatusCode + " " + $resp.StatusDescription) -ForegroundColor Red
    } else {
      Write-Host ("ERR " + $_.Exception.Message) -ForegroundColor Red
    }
    return $null
  }
}

function Show-Probe {
  Write-Cmd 'Invoke-RestMethod http://localhost:8092/internal/resilience | ConvertTo-Json -Depth 5'
  Invoke-RestMethod http://localhost:8092/internal/resilience | ConvertTo-Json -Depth 5
}

function Show-Queues {
  Write-Cmd "docker compose exec rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged | Select-String 'repair-ticket-created|bill-paid'"
  docker compose exec rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged | Select-String 'repair-ticket-created|bill-paid'
}

function Get-OpenCounts {
  $sql = "SELECT resident_id, COUNT(*) FROM repair_tickets WHERE status IN ('OPEN','IN_PROGRESS') GROUP BY resident_id;"
  $out = & docker compose exec -T repair-db mysql -N -urepair_user -prepair-pass-123 repair_db -e $sql 2>$null
  $map = @{}
  foreach ($line in $out) {
    if ($line -match '^\s*(\d+)\s+(\d+)\s*$') { $map[[int]$Matches[1]] = [int]$Matches[2] }
  }
  return $map
}

function Get-ResidentIds {
  $out = & docker compose exec -T resident-db mysql -N -uresident_user -president-pass-123 resident_db -e "SELECT id FROM residents ORDER BY id;" 2>$null
  $ids = @()
  foreach ($line in $out) {
    if ($line -match '^\s*(\d+)\s*$') { $ids += [int]$Matches[1] }
  }
  return $ids
}

function Select-FreeResident {
  # 自动挑一个未完成工单 < 2 的业主，避免重复录制时撞上 409 配额上限
  $prefer = @(10, 12, 6, 7, 26, 27, 36, 37, 43, 44, 4, 8, 28, 29, 30, 31, 32, 33, 34, 35, 38, 39, 40, 41, 42, 3, 5, 9, 11, 13, 1, 2)
  $open = Get-OpenCounts
  $ids = Get-ResidentIds
  foreach ($id in $prefer + $ids) {
    if ($ids -notcontains $id) { continue }
    $cnt = 0
    if ($open.ContainsKey($id)) { $cnt = $open[$id] }
    if ($cnt -lt 2) { return @{ Id = $id; Open = $cnt } }
  }
  throw "没有可用业主：所有业主未完成工单都已达到上限 2，请先清理测试工单或调大配额"
}

function Invoke-DockerDemo {
  Write-Host ""
  Write-Host "===== Docker 管理 =====" -ForegroundColor Magenta

  Write-Cmd 'docker compose ps --format "table {{.Name}}\t{{.Status}}"'
  docker compose ps --format "table {{.Name}}\t{{.Status}}"

  Write-Cmd 'docker compose stop payment-service'
  docker compose stop payment-service
  Write-Cmd 'docker compose ps -a payment-service'
  docker compose ps -a payment-service

  Write-Cmd 'docker compose start payment-service'
  docker compose start payment-service
  Write-Info '等待 payment-service 变为 healthy ...'
  [void](Wait-Healthy 'payment-service' 90)
  Write-Cmd 'docker compose ps payment-service'
  docker compose ps payment-service

  Write-Cmd 'docker compose logs --tail 8 payment-service'
  docker compose logs --tail 8 payment-service
}

function Invoke-FuseDemo {
  Write-Host ""
  Write-Host "===== 熔断实验 =====" -ForegroundColor Magenta

  # 初始确保 resident-service 正常
  $st = (docker compose ps --format '{{.Status}}' resident-service 2>$null | Out-String).Trim()
  if ($st -notmatch 'healthy') {
    Write-Cmd 'docker compose start resident-service'
    docker compose start resident-service
    Write-Info '等待 resident-service 变为 healthy ...'
    [void](Wait-Healthy 'resident-service' 120)
  }

  $free = Select-FreeResident
  $rid = $free.Id
  Write-Info ("自动选择业主 residentId=" + $rid + "（当前未完成工单 " + $free.Open + " 张，上限 2）")

  Write-Cmd 'docker compose ps resident-service'
  docker compose ps resident-service
  Show-Probe

  Write-Cmd 'docker compose stop resident-service'
  docker compose stop resident-service
  Write-Cmd 'docker compose ps -a resident-service'
  docker compose ps -a resident-service

  $bodyFail = '{"residentId":' + $rid + ',"title":"熔断演示","description":"停下游后连续请求","location":"1-301"}'
  Write-Info '连续 6 次创建报修（间隔 1 秒，避开 5 次/秒限流）→ 预期全部 HTTP 503'
  for ($i = 1; $i -le 6; $i++) {
    [void](Invoke-Api -Method 'POST' -Path '/api/repair-tickets' -Body $bodyFail -StatusOnly)
    Start-Sleep -Seconds 1
  }
  Show-Probe

  Write-Cmd 'docker compose start resident-service'
  docker compose start resident-service
  Write-Info '等待 resident-service 变为 healthy 后再等 6 秒（Nacos 注册 + 熔断打开期 10 秒）...'
  [void](Wait-Healthy 'resident-service' 120)
  Start-Sleep -Seconds 6
  Write-Cmd 'docker compose ps resident-service'
  docker compose ps resident-service

  Write-Info '半开 3 次试探：连续 3 次查询成功（HTTP 200）'
  for ($i = 1; $i -le 3; $i++) {
    [void](Invoke-Api -Method 'GET' -Path ('/api/repair-tickets?residentId=' + $rid) -StatusOnly)
    Start-Sleep -Milliseconds 700
  }

  $bodyOk = '{"residentId":' + $rid + ',"title":"熔断恢复-成功","description":"恢复后创建成功","location":"1-301"}'
  [void](Invoke-Api -Method 'POST' -Path '/api/repair-tickets' -Body $bodyOk)
  Show-Probe
}

function Invoke-MqDemo {
  Write-Host ""
  Write-Host "===== MQ 积压实验 =====" -ForegroundColor Magenta

  # 初始确保 notice-service 正常
  $st = (docker compose ps --format '{{.Status}}' notice-service 2>$null | Out-String).Trim()
  if ($st -notmatch 'healthy') {
    Write-Cmd 'docker compose start notice-service'
    docker compose start notice-service
    Write-Info '等待 notice-service 变为 healthy ...'
    [void](Wait-Healthy 'notice-service' 120)
  }

  $free = Select-FreeResident
  $rid = $free.Id
  Write-Info ("自动选择业主 residentId=" + $rid + "（当前未完成工单 " + $free.Open + " 张，上限 2）")

  Write-Info '初始队列状态（Ready 应为 0）'
  Show-Queues

  Write-Cmd 'docker compose stop notice-service'
  docker compose stop notice-service
  Write-Cmd 'docker compose ps -a notice-service'
  docker compose ps -a notice-service

  $body = '{"residentId":' + $rid + ',"title":"MQ积压演示","description":"先停消费者再发消息","location":"2-201"}'
  [void](Invoke-Api -Method 'POST' -Path '/api/repair-tickets' -Body $body)

  Start-Sleep -Seconds 2
  Write-Info 'notice 队列应出现 Ready=1，payment 队列仍为 0'
  Show-Queues

  Write-Host ""
  Write-Warn2 ">>> 现在可以切到浏览器刷新 http://localhost:15672（Queues and Streams），查看 notice.repair-ticket-created.queue 的 Ready=1。"
  Write-Warn2 ">>> 看完后回到本窗口，按回车继续启动 notice-service。"
  [void](Read-Host)

  Write-Cmd 'docker compose start notice-service'
  docker compose start notice-service
  Write-Info '等待 notice-service 变为 healthy 后再等 3 秒 ...'
  [void](Wait-Healthy 'notice-service' 120)
  Start-Sleep -Seconds 3
  Write-Cmd 'docker compose ps notice-service'
  docker compose ps notice-service

  Write-Info '队列应全部回到 Ready=0'
  Show-Queues

  Write-Cmd 'docker compose exec notice-db mysql --default-character-set=utf8mb4 -unotice_user -pnotice-pass-123 notice_db -e "SELECT id,ticket_id,resident_id,title,status,received_at FROM ticket_notifications ORDER BY id DESC LIMIT 3;"'
  docker compose exec notice-db mysql --default-character-set=utf8mb4 -unotice_user -pnotice-pass-123 notice_db -e "SELECT id,ticket_id,resident_id,title,status,received_at FROM ticket_notifications ORDER BY id DESC LIMIT 3;"
}

function Invoke-Check {
  Write-Host ""
  Write-Host "===== 状态检查 =====" -ForegroundColor Magenta
  Write-Cmd 'docker compose ps --format "table {{.Name}}\t{{.Status}}"'
  docker compose ps --format "table {{.Name}}\t{{.Status}}"
  Show-Probe
  Show-Queues
  $open = Get-OpenCounts
  $ids = Get-ResidentIds
  $rows = @()
  foreach ($id in $ids) {
    $c = 0
    if ($open.ContainsKey($id)) { $c = $open[$id] }
    if ($c -lt 2) { $rows += ("residentId=" + $id + " (" + $c + "/2)") }
  }
  Write-Info '还有余量的业主（未完成工单 < 2，可继续演示）：'
  if ($rows.Count -gt 0) { Write-Ok ($rows -join '、') }
  else { Write-Warn2 '没有空闲业主，请先清理测试工单' }
}

function Show-Menu {
  Write-Host ""
  Write-Host "========== 微服务验收演示 ==========" -ForegroundColor Cyan
  Write-Host "  1. Docker管理"
  Write-Host "  2. 熔断"
  Write-Host "  3. MQ积压实验"
  Write-Host "  4. 健康检查"
  Write-Host "  0. 退出"
  Write-Host "====================================" -ForegroundColor Cyan
}

$key = $Action.Trim()
if ($key -eq '') {
  Show-Menu
  $key = (Read-Host "输入编号或名称（如 2 或 熔断）").Trim()
}

$k = $key.ToLower()
if ($k -match '^1$|^docker|docker管理') {
  Invoke-DockerDemo
} elseif ($k -match '^2$|^熔断|fuse|circuit') {
  Invoke-FuseDemo
} elseif ($k -match '^3$|^mq|mq积压') {
  Invoke-MqDemo
} elseif ($k -match '^4$|^检查|^status|^check|健康') {
  Invoke-Check
} elseif ($k -match '^0$|^退出|^exit$|^q$') {
  return
} else {
  Write-Warn2 ("未识别的选项：" + $key)
  Write-Info "可用选项：1/Docker管理、2/熔断、3/MQ积压、4/检查、0/退出"
}
