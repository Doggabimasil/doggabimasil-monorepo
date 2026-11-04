# WSL2에서 실행 중인 질문 서버(start_ai_handoff.py)의 app-development.json을
# 디버그 앱 내부 저장소로 옮기고 adb reverse로 기기의 127.0.0.1을 PC 서버에 연결한다.
# 설정 파일에는 개발 토큰이 들어 있으므로 Git·APK·공용 로그에 넣지 않는다.
#
# 사용(Windows PowerShell, 디버그 앱 설치 후):
#   powershell -ExecutionPolicy Bypass -File frontend\scripts\push-ai-dev-config.ps1 -ServerRepo '~/doggabimasil-server'
# WSL이 서버 포트를 Windows로 넘기지 않아 중계 포트를 쓰는 경우: -HostPort 18081
param(
    # WSL Ubuntu 안의 서버 저장소 루트(개인 경로는 인자로만 받는다)
    [Parameter(Mandatory = $true)][string]$ServerRepo,
    [string]$Distro = 'Ubuntu',
    [string]$Package = 'kr.doggabi.masil',
    [string]$Device = '',
    # Windows 쪽에서 서버에 닿는 포트. 비우면 설정 파일의 port와 같다.
    [int]$HostPort = 0
)
$ErrorActionPreference = 'Stop'
$adbArgs = @()
if ($Device) { $adbArgs = @('-s', $Device) }

$temp = Join-Path ([System.IO.Path]::GetTempPath()) ("ai-dev-" + [guid]::NewGuid() + ".json")
try {
    # 경로를 WSL에서 해석해 그대로 복사한다(내용을 화면에 출력하지 않는다).
    $remote = "$ServerRepo/backend/data/handoff/app-development.json"
    wsl.exe -d $Distro -- bash -lc "cat $remote" | Set-Content -Encoding Ascii -NoNewline $temp
    if ((Get-Item $temp).Length -eq 0) { throw "app-development.json을 읽지 못했습니다. 서버가 준비 완료 경로를 출력했는지 확인하세요." }
    $port = (Get-Content -Raw $temp | ConvertFrom-Json).port

    & adb @adbArgs push $temp /data/local/tmp/ai-dev.json | Out-Null
    # 복사·권한 변경은 앱 권한(run-as) 안에서 함께 실행하고, 임시 파일은 성공 여부와 관계없이 지운다.
    & adb @adbArgs shell "run-as $Package sh -c 'cp /data/local/tmp/ai-dev.json files/app-development.json && chmod 600 files/app-development.json'; s=`$?; rm -f /data/local/tmp/ai-dev.json; exit `$s"
    if ($LASTEXITCODE -ne 0) { throw "run-as 복사 실패: 디버그 빌드가 설치되어 있는지 확인하세요." }
    if ($HostPort -eq 0) { $HostPort = $port }
    # 기기 쪽 주소(설정의 baseUrl 포트)는 그대로 두고, PC 쪽 연결 포트만 바꾼다.
    & adb @adbArgs reverse "tcp:$port" "tcp:$HostPort" | Out-Null
    & adb @adbArgs shell am force-stop $Package
    Write-Output "디버그 앱에 개발 설정을 넣고 adb reverse tcp:$port -> PC tcp:$HostPort 를 열었습니다. 앱을 다시 실행하세요."
} finally {
    Remove-Item -Force -ErrorAction SilentlyContinue $temp
}
