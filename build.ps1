$ErrorActionPreference = "Stop"

$SdkRoot = "$env:LOCALAPPDATA\Android\Sdk"
$BuildTools = "$SdkRoot\build-tools\34.0.0"
$PlatformJar = "$SdkRoot\platforms\android-34\android.jar"

# Find JDK
$JavaBin = $null
if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\javac.exe")) {
    $JavaBin = "$env:JAVA_HOME\bin"
} elseif (Get-Command javac.exe -ErrorAction SilentlyContinue) {
    $JavaBin = Split-Path (Get-Command javac.exe).Source
} else {
    $candidates = Get-ChildItem -Path "$env:USERPROFILE\.jdks", "C:\Program Files\Microsoft", "C:\Program Files\Eclipse Adoptium", "C:\Program Files\Java" -Filter "javac.exe" -Recurse -ErrorAction SilentlyContinue
    if ($candidates) {
        $JavaBin = Split-Path $candidates[0].FullName
        $env:JAVA_HOME = Split-Path $JavaBin
    }
}

if (-not $JavaBin) {
    throw "JDK not found. Please install OpenJDK 17 or set JAVA_HOME."
}

$env:PATH = "$JavaBin;$env:PATH"
Write-Host "Using JDK at: $JavaBin"

$BuildDir = Join-Path $PSScriptRoot "build"
if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
New-Item -ItemType Directory -Path "$BuildDir\res", "$BuildDir\gen", "$BuildDir\classes", "$BuildDir\dex" | Out-Null

# 1. Compile resources with aapt2
$resFiles = Get-ChildItem -Path "$PSScriptRoot\res" -File -Recurse
foreach ($file in $resFiles) {
    & "$BuildTools\aapt2.exe" compile $file.FullName -o "$BuildDir\res"
    if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }
}

# 2. Link resources and generate R.java + unaligned APK
$compiledRes = Get-ChildItem -Path "$BuildDir\res" -Filter "*.flat" | ForEach-Object { $_.FullName }
& "$BuildTools\aapt2.exe" link `
    -o "$BuildDir\app-unaligned.apk" `
    --manifest "$PSScriptRoot\AndroidManifest.xml" `
    -I $PlatformJar `
    --java "$BuildDir\gen" `
    $compiledRes
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

# 3. Compile Java sources
$javaFiles = @(Get-ChildItem -Path "$PSScriptRoot\src", "$BuildDir\gen" -Filter "*.java" -Recurse | ForEach-Object { $_.FullName })
& "$JavaBin\javac.exe" --release 11 -classpath $PlatformJar -d "$BuildDir\classes" $javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

# 4. Convert .class files to classes.dex using d8
$classFiles = Get-ChildItem -Path "$BuildDir\classes" -Filter "*.class" -Recurse | ForEach-Object { $_.FullName }
& "$BuildTools\d8.bat" --lib $PlatformJar --output "$BuildDir\dex" $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

# 5. Add classes.dex to the APK (zip update via jar or Python zipfile)
python -c "import zipfile; z = zipfile.ZipFile(r'$BuildDir\app-unaligned.apk', 'a'); z.write(r'$BuildDir\dex\classes.dex', 'classes.dex'); z.close()"
if ($LASTEXITCODE -ne 0) { throw "Adding classes.dex failed" }

# 6. Zipalign the APK
& "$BuildTools\zipalign.exe" -f 4 "$BuildDir\app-unaligned.apk" "$BuildDir\app-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

# 7. Generate debug keystore if missing and sign the APK
$Keystore = "$BuildDir\debug.keystore"
if (-not (Test-Path $Keystore)) {
    & "$JavaBin\keytool.exe" -genkeypair -v -keystore $Keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$OutApk = Join-Path $PSScriptRoot "app-debug.apk"
& "$BuildTools\apksigner.bat" sign --ks $Keystore --ks-pass pass:android --key-pass pass:android --out $OutApk "$BuildDir\app-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

# 8. Verify signature
& "$BuildTools\apksigner.bat" verify --verbose $OutApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Write-Host "Successfully built and signed: $OutApk"
