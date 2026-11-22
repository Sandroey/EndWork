# frp 隧道看门狗 —— 保证「机器开机 + 有网」时隧道一直是活的
# 用法（管理员 PowerShell）:
#   powershell -ExecutionPolicy Bypass -File D:\EndWork\tools\frp-watchdog.ps1
# 注册计划任务（开机 + 每 3 分钟）:
#   schtasks /Create /TN "FrpTunnelWatchdog" /SC MINUTE /MO 3 /RL HIGHEST /F ^
#     /TR "powershell -WindowStyle Hidden -ExecutionPolicy Bypass -File D:\EndWork\tools\frp-watchdog.ps1 -Once"
#   schtasks /Create /TN "FrpTunnelWatchdogBoot" /SC ONSTART /DELAY 0000:30 /RU SYSTEM /RL HIGHEST /F ^
#     /TR "powershell -WindowStyle Hidden -ExecutionPolicy Bypass -File D:\EndWork\tools\frp-watchdog.ps1 -Once"

param(
    [string]$Node      = 'frp-six.com',   # 穿透节点域名
    [int]   $RemotePort = 60445,          # 隧道对外端口
    [int]   $LocalPort  = 3389,           # 你本机被穿透的服务端口
    [string]$LogFile    = 'D:\EndWork\tools\frp-watchdog.log',
    [switch]$Once
)

function Write-Log([string]$msg) {
    $line = '{0}  {1}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $msg
    Add-Content -Path $LogFile -Value $line -Encoding UTF8
}

function Test-Tcp([string]$host_, [int]$port, [int]$timeoutMs = 3000) {
    $c = New-Object System.Net.Sockets.TcpClient
    try {
        $t = $c.ConnectAsync($host_, $port)
        return ($t.Wait($timeoutMs) -and $c.Connected)
    } catch { return $false } finally { $c.Close() }
}

function Test-Internet {
    # 只测出站连通性：能连节点 7000 端口即可（frp 用的是出站长连接）
    return (Test-Tcp $Node 7000 4000) -or (Test-Tcp '223.5.5.5' 443 3000)
}

function Restart-Tunnel {
    Write-Log '隧道不通 -> 尝试重启 SakuraFrp 客户端'
    foreach ($n in 'SakuraFrpService', 'SakuraLauncher') {
        $p = Get-Process -Name $n -ErrorAction SilentlyContinue
        if ($p) { $p | Stop-Process -Force -ErrorAction SilentlyContinue; Write-Log "已结束进程 $n" }
    }
    Start-Sleep -Seconds 2
    $exe = 'C:\Program Files\SakuraFrpLauncher\SakuraLauncher.exe'
    if (Test-Path $exe) {
        Start-Process -FilePath $exe -ArgumentList '--silent' -ErrorAction SilentlyContinue
        Write-Log '已重新拉起 SakuraLauncher'
    } else {
        Write-Log "找不到客户端: $exe"
    }
}

function Invoke-Check {
    if (-not (Test-Internet)) {
        Write-Log '无外网出口（离线 / 网卡休眠），跳过重启，等待网络恢复'
        return
    }
    if (-not (Test-Tcp '127.0.0.1' $LocalPort 2000)) {
        Write-Log "本地服务 $LocalPort 未监听（被穿透的程序没启动），只检查隧道"
    }
    if (Test-Tcp $Node $RemotePort 5000) {
        Write-Log "OK  ${Node}:${RemotePort} 可连"
    } else {
        Write-Log "FAIL ${Node}:${RemotePort} 不可连"
        Restart-Tunnel
        Start-Sleep -Seconds 25
        if (Test-Tcp $Node $RemotePort 5000) { Write-Log '重启后恢复 OK' }
        else { Write-Log '重启后仍失败：节点维护 / 隧道未启动 / 远程端口已变（登录面板核对）' }
    }
}

if ($Once) { Invoke-Check; return }

Write-Log '看门狗启动'
while ($true) {
    try { Invoke-Check } catch { Write-Log "异常: $($_.Exception.Message)" }
    # 日志超过 5MB 自动截断
    if ((Test-Path $LogFile) -and ((Get-Item $LogFile).Length -gt 5MB)) {
        Move-Item $LogFile "$LogFile.bak" -Force
    }
    Start-Sleep -Seconds 180
}