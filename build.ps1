param(
 [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk",
 [string]$JavaHome = 'C:\Program Files\Android\Android Studio\jbr',
 [string]$BuildTools = '36.0.0',
 [string]$Platform = 'android-37',
 [string]$BuildDirectory = '',
 [string]$ServiceOrigin = '',
 [string]$PairingOrigin = "",
 [string]$ReleaseKeystore,
 [string]$BundleTool,
 [string]$KeyAlias
)
$ErrorActionPreference='Stop'
$base=$PSScriptRoot
$build=if ($BuildDirectory) { $BuildDirectory } else { Join-Path $base ('build/' + [Guid]::NewGuid().ToString('N')) }
$tools=Join-Path $Sdk "build-tools\$BuildTools"
$android=Join-Path $Sdk "platforms\$Platform\android.jar"
$env:JAVA_HOME=$JavaHome
$env:PATH="$JavaHome\bin;$env:PATH"
function Check { if ($LASTEXITCODE -ne 0) { throw "Build command failed: $LASTEXITCODE" } }
New-Item -ItemType Directory -Force "$build\classes","$build\dex" | Out-Null
if ($ServiceOrigin -and $ServiceOrigin -notmatch '^https://[a-zA-Z0-9.-]+(:[0-9]{1,5})?(/public)?$') { throw 'Provide a valid HTTPS service origin.' }
if ($ReleaseKeystore -and (!$KeyAlias -or !$env:CALLMATE_STORE_PASSWORD -or !$env:CALLMATE_KEY_PASSWORD)) { throw 'Release signing requires an alias and signing passwords.' }
if ($PairingOrigin -and $PairingOrigin -notmatch '^https://[a-zA-Z0-9.-]+$') { throw 'Invalid pairing origin.' }
$generated = Join-Path $build 'ServiceConfig.java'
"package lk.callmate.community; final class ServiceConfig { static final String ORIGIN = `"$ServiceOrigin`"; static final String PAIRING = `"$PairingOrigin`"; }" | Set-Content -LiteralPath $generated -Encoding ascii
& "$tools\aapt2.exe" compile --dir "$base\native\res" -o "$build\resources.zip"; Check
& "$tools\aapt2.exe" link -o "$build\base.apk" -I $android --manifest "$base\native\AndroidManifest.xml" "$build\resources.zip" --version-code 29 --version-name '0.9.16'; Check
$sources=@(Get-ChildItem "$base\native\src" -Recurse -Filter *.java | ForEach-Object FullName)
& "$JavaHome\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -classpath $android -d "$build\classes" @sources $generated; Check
& "$JavaHome\bin\jar.exe" cf "$build\classes.jar" -C "$build\classes" .; Check
& "$tools\d8.bat" --lib $android --min-api 26 --output "$build\dex" "$build\classes.jar"; Check
Copy-Item "$build\base.apk" "$build\unsigned.apk" -Force
Push-Location "$build\dex"
try { & "$tools\aapt.exe" add "$build\unsigned.apk" classes.dex; Check } finally { Pop-Location }
& "$tools\zipalign.exe" -f 4 "$build\unsigned.apk" "$build\aligned.apk"; Check
if ($ReleaseKeystore) {
 $apk = Join-Path $base 'CallMate-Community-0.9.16.apk'
 & "$tools\apksigner.bat" sign --ks $ReleaseKeystore --ks-key-alias $KeyAlias --ks-pass env:CALLMATE_STORE_PASSWORD --key-pass env:CALLMATE_KEY_PASSWORD --out $apk "$build\aligned.apk"; Check
} else {
 $apk = Join-Path $base 'CallMate-Community-debug.apk'
 if (!(Test-Path "$build\debug.keystore")) {
  & "$JavaHome\bin\keytool.exe" -genkeypair -keystore "$build\debug.keystore" -storepass android -keypass android -alias androiddebugkey -dname 'CN=CallMate Development' -keyalg RSA -keysize 2048 -validity 3650; Check
 }
 & "$tools\apksigner.bat" sign --ks "$build\debug.keystore" --ks-pass pass:android --key-pass pass:android --out $apk "$build\aligned.apk"; Check
}
& "$tools\apksigner.bat" verify --verbose $apk; Check
Write-Output "Built $apk"

if ($BundleTool) {
 $java = Join-Path $JavaHome 'bin/java.exe'
 $proto = Join-Path $build 'base-proto.apk'
 & "$tools\aapt2.exe" convert "$build\base.apk" --output-format proto -o $proto; Check
 Add-Type -AssemblyName System.IO.Compression.FileSystem
 $module = Join-Path $build 'bundle-module.zip'
 $inputZip = [IO.Compression.ZipFile]::OpenRead($proto)
 try {
  $output = [IO.File]::Create($module)
  $bundleZip = [IO.Compression.ZipArchive]::new($output,[IO.Compression.ZipArchiveMode]::Create)
  try {
   foreach ($entry in $inputZip.Entries) {
    $name = if ($entry.FullName -eq 'AndroidManifest.xml') {'manifest/AndroidManifest.xml'} else {$entry.FullName}
    $outStream = $bundleZip.CreateEntry($name).Open()
    $inStream = $entry.Open()
    try {$inStream.CopyTo($outStream)} finally {$inStream.Dispose(); $outStream.Dispose()}
   }
   [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($bundleZip,"$build\dex\classes.dex",'dex/classes.dex') | Out-Null
  } finally {$bundleZip.Dispose(); $output.Dispose()}
 } finally {$inputZip.Dispose()}
 $aab = [IO.Path]::ChangeExtension($apk,'.aab')
 & $java -jar $BundleTool build-bundle "--modules=$module" "--output=$aab" --overwrite; Check
 if ($ReleaseKeystore) {
  & "$JavaHome\bin\jarsigner.exe" -keystore $ReleaseKeystore -storepass:env CALLMATE_STORE_PASSWORD -keypass:env CALLMATE_KEY_PASSWORD $aab $KeyAlias; Check
 }
 & $java -jar $BundleTool validate "--bundle=$aab"; Check
 Write-Output "Built $aab"
}
