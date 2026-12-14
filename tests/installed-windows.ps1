$ErrorActionPreference='Stop'
function Invoke-CheckedProgram($path,$arguments) {
    $proc=Start-Process $path -ArgumentList $arguments -PassThru -NoNewWindow
    if (!$proc.WaitForExit(90000)) { $proc.Kill(); throw "Timed out $path" }
    if ($proc.ExitCode -ne 0) {throw "Exit $($proc.ExitCode) $path"}
}
function Remove-InstalledCopy($directory) {
    $remover=Get-ChildItem "$directory\unins*.exe" | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
    if (!$remover) { throw 'Missing uninstall program' }
    Invoke-CheckedProgram $remover.FullName '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART'
    for ($i=0; $i -lt 100; $i++) {
        if (!(Test-Path "$directory\unins*.exe") -and !(Test-Path "$directory\TelefonHooshmand.exe")) { return }
        Start-Sleep -Milliseconds 200
    }
    throw 'Timed out waiting for the uninstall process to finish'
}
$file=(Get-Item candidate/TelefonHooshmand-2.1.9-x64.exe).FullName
if ((Get-FileHash $file -Algorithm SHA256).Hash -ne '8ac89db03f234b3d308ff3568f6f1c30ffe7757d0e306f7db3d3fb6b35252c88') {throw 'Candidate digest'}
if ((Get-AuthenticodeSignature $file).Status.ToString() -ne 'NotSigned') {throw 'Unexpected signature change'}
$dest="$env:RUNNER_TEMP\Telefon"
Invoke-CheckedProgram $file "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /DIR=$dest"
Invoke-CheckedProgram "$dest\TelefonHooshmand.exe" '--test-window'
Remove-InstalledCopy $dest
if (Test-Path "$dest\TelefonHooshmand.exe") {throw 'Uninstall failed'}
Invoke-CheckedProgram $file "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /DIR=$dest"
Invoke-CheckedProgram "$dest\TelefonHooshmand.exe" '--test-window'
Write-Host "PASS: install, launch, uninstall, reinstall and launch"
$check="$dest\InstalledChecks.exe"
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:exe /platform:x64 /codepage:65001 "/out:$check" /r:System.Windows.Forms.dll /r:System.Web.Extensions.dll /r:System.Drawing.dll "/r:$dest\Microsoft.Web.WebView2.Core.dll" "/r:$dest\Microsoft.Web.WebView2.WinForms.dll" tests\InstalledDesktopChecks.cs
if ($LASTEXITCODE) {throw 'Could not build offline checks'}
$env:WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS='--autoplay-policy=no-user-gesture-required'
Invoke-CheckedProgram $check (Resolve-Path 'tests\fixtures\loopback.js').Path
Remove-Item $check
Remove-InstalledCopy $dest
if (Test-Path "$dest\TelefonHooshmand.exe") {throw 'Final uninstall failed'}
