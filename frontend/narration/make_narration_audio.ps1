# 검수한 해설 대본(txt)을 Windows 기본 한국어 음성(Microsoft Heami)으로 WAV 음원으로 만든다.
# 사용: powershell -ExecutionPolicy Bypass -File frontend\narration\make_narration_audio.ps1
# 내부 시연용 합성 음성이다. 인물 목소리 확정·Gemini TTS 연결 후 같은 대본으로 교체한다.
param(
    [string]$Script = "$PSScriptRoot\jeongneung_01.txt",
    [string]$Output = "$PSScriptRoot\..\app\src\main\assets\narration\jeongneung_01.wav",
    [int]$Rate = 1
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech

$synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
$voice = $synth.GetInstalledVoices() | Where-Object { $_.VoiceInfo.Culture.Name -eq 'ko-KR' } | Select-Object -First 1
if (-not $voice) { throw 'ko-KR 음성이 설치되어 있지 않습니다. Windows 설정 > 시간 및 언어 > 음성에서 한국어 음성을 추가하세요.' }
$synth.SelectVoice($voice.VoiceInfo.Name)
$synth.Rate = $Rate

# 16kHz 16bit 모노: 음성 해설에 충분하고 앱 크기를 줄인다.
$format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$outPath = [System.IO.Path]::GetFullPath($Output)
$synth.SetOutputToWaveFile($outPath, $format)

# 문단 사이에 짧은 쉼을 넣는다.
$paragraphs = (Get-Content -Raw -Encoding UTF8 $Script) -split "(\r?\n){2,}" | Where-Object { $_.Trim() }
# 문화권을 지정하지 않으면 시스템 언어(en-US 등)로 읽어 한글이 빠진다.
$prompt = New-Object System.Speech.Synthesis.PromptBuilder([System.Globalization.CultureInfo]::GetCultureInfo('ko-KR'))
foreach ($p in $paragraphs) {
    $prompt.AppendText($p.Trim())
    $prompt.AppendBreak([TimeSpan]::FromMilliseconds(450))
}
$synth.Speak($prompt)
$synth.SetOutputToNull()
$synth.Dispose()

$bytes = (Get-Item $outPath).Length
$seconds = [math]::Round(($bytes - 44) / 32000, 1)
Write-Output "voice=$($voice.VoiceInfo.Name) rate=$Rate seconds=$seconds output=$outPath"
