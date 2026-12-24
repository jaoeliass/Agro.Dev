param(
    [Parameter(Mandatory=$true)]
    [string]$AndroidSdkPath,
    [ValidateSet('Offline','Online')]
    [string]$Variant = 'Offline',
    [string]$SigningKeystorePath = '',
    [string]$OutputApkPath = ''
)

$ErrorActionPreference = 'Stop'
$project = $PSScriptRoot
$sdk = (Resolve-Path $AndroidSdkPath).Path
$platform = Get-ChildItem -LiteralPath (Join-Path $sdk 'platforms') -Directory | Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'android.jar') } | Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
$tools = Get-ChildItem -LiteralPath (Join-Path $sdk 'build-tools') -Directory | Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
$java = Get-Command javac -ErrorAction Stop
$keytool = Get-Command keytool -ErrorAction Stop
$javacPath = $java.Source
$keytoolPath = $keytool.Source
$aapt = Join-Path $tools 'aapt.exe'
$d8 = Join-Path $tools 'd8.bat'
$zipalign = Join-Path $tools 'zipalign.exe'
$apksigner = Join-Path $tools 'apksigner.bat'
$work = Join-Path $project 'build-manual'
$classes = Join-Path $work 'classes'
$dex = Join-Path $work 'dex'
$apkUnaligned = Join-Path $work 'CampoClaro-unaligned.apk'
$apkAligned = Join-Path $work 'CampoClaro-aligned.apk'
$apkOut = if ($Variant -eq 'Online') { Join-Path $project '..\AgroDev-Online.apk' } else { Join-Path $project '..\AgroDev.apk' }
$keystore = if ($SigningKeystorePath) { (Resolve-Path -LiteralPath $SigningKeystorePath).Path } else { Join-Path $work 'agrodev-desenvolvimento.keystore' }
if ($OutputApkPath) { $apkOut = [System.IO.Path]::GetFullPath($OutputApkPath) }
$androidJar = Join-Path $platform 'android.jar'
$webRoot = if ($Variant -eq 'Online') { Join-Path $project '..\online' } else { Join-Path $project '..' }
$manifest = if ($Variant -eq 'Online') { Join-Path $project 'app\src\main\AndroidManifest-online.xml' } else { Join-Path $project 'app\src\main\AndroidManifest.xml' }
$versionCode = if ($Variant -eq 'Online') { 6 } else { 35 }
$versionName = if ($Variant -eq 'Online') { '3.0.4' } else { '2.8.15' }
$assets = Join-Path $project 'app\src\main\assets'

foreach ($path in @($aapt,$d8,$zipalign,$apksigner,$androidJar)) {
    if (-not (Test-Path $path)) { throw "Ferramenta Android não encontrada: $path" }
}
New-Item -ItemType Directory -Force -Path $classes,$dex,$assets | Out-Null
$manifestForBuild = Join-Path $work 'AndroidManifest.xml'
Copy-Item -LiteralPath $manifest -Destination $manifestForBuild -Force
if ($Variant -eq 'Offline') {
    $onlineAsset = Join-Path $assets 'online.js'
    if (Test-Path -LiteralPath $onlineAsset) { Remove-Item -LiteralPath $onlineAsset -Force }
}
$webFiles = @('index.html','app.js','export-date-picker.js','app-improvements.js','styles.css','manifest.json','sw.js','logo.png')
if ($Variant -eq 'Online') { $webFiles += 'online.js' }
foreach ($file in $webFiles) {
    Copy-Item -LiteralPath (Join-Path $webRoot $file) -Destination (Join-Path $assets $file) -Force
}

& $javacPath -source 8 -target 8 -bootclasspath $androidJar -d $classes (Join-Path $project 'app\src\main\java\br\com\campoclaro\app\MainActivity.java')
if ($LASTEXITCODE -ne 0) { throw 'Falha ao compilar a atividade Android.' }

$compiledClasses = Get-ChildItem -LiteralPath $classes -Filter '*.class' -Recurse | ForEach-Object { $_.FullName }
if (-not $compiledClasses) { throw 'Nenhuma classe Android foi compilada.' }
& $d8 --lib $androidJar --min-api 24 --output $dex $compiledClasses
if ($LASTEXITCODE -ne 0) { throw 'Falha ao gerar o código DEX.' }

& $aapt package -f --min-sdk-version 24 --target-sdk-version 32 --version-code $versionCode --version-name $versionName `
    -M $manifestForBuild `
    -S (Join-Path $project 'app\src\main\res') `
    -A (Join-Path $project 'app\src\main\assets') `
    -I $androidJar -F $apkUnaligned
if ($LASTEXITCODE -ne 0) { throw 'Falha ao empacotar telas e recursos do app.' }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($apkUnaligned, [System.IO.Compression.ZipArchiveMode]::Update)
try { [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Join-Path $dex 'classes.dex'), 'classes.dex', [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null }
finally { $zip.Dispose() }

if (-not (Test-Path $keystore)) {
    & $keytoolPath -genkeypair -v -keystore $keystore -storepass android -alias campoclaro -keypass android `
        -dname 'CN=Campo Claro, O=Campo Claro, C=BR' -keyalg RSA -keysize 2048 -validity 10000
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao criar a chave local de assinatura.' }
}

& $zipalign -f 4 $apkUnaligned $apkAligned
if ($LASTEXITCODE -ne 0) { throw 'Falha ao alinhar o APK.' }
& $apksigner sign --ks $keystore --ks-pass pass:android --key-pass pass:android --ks-key-alias campoclaro --out $apkOut $apkAligned
if ($LASTEXITCODE -ne 0) { throw 'Falha ao assinar o APK.' }
& $apksigner verify --verbose $apkOut
if ($LASTEXITCODE -ne 0) { throw 'A assinatura do APK não foi validada.' }

Write-Output "APK pronto: $apkOut"
