# Packs the jpackage app-image into a single standalone Windows ditto3D.exe
# matching dittoCAD's portable packaging:
#   - Unpacks cleanly into %LOCALAPPDATA%\ditto3D\builds\<id> (never beside ditto3D.exe)
#   - Wears ditto3d.ico and Windows VersionInfo
#   - Embeds the OpeningCard splash PNG for immediate native splash + Java -splash handoff
param(
    [Parameter(Mandatory)][string]$Image,
    [Parameter(Mandatory)][string]$Out,
    [Parameter(Mandatory)][string]$Icon,
    [Parameter(Mandatory)][string]$Splash,
    [string]$Version = '0.1.0'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem

$cfgPath = Join-Path $Image 'app\ditto3D.cfg'
if (-not (Test-Path $cfgPath)) { throw "Missing jpackage config: $cfgPath" }
if (-not (Test-Path $Icon)) { throw "Missing icon file: $Icon" }
if (-not (Test-Path $Splash)) { throw "Missing splash image: $Splash" }

$cfg = Get-Content $cfgPath
$main = ($cfg | Where-Object { $_ -like 'app.mainclass=*' } | Select-Object -First 1) -replace '^app\.mainclass=', ''
if (-not $main) { throw "No app.mainclass in $cfgPath" }

$options = @(
    $cfg |
    Where-Object { $_ -like 'java-options=*' } |
    ForEach-Object { $_ -replace '^java-options=', '' } |
    Where-Object { $_ -notlike '-Djpackage.app-version=*' } |
    ForEach-Object { $_ -replace '\$APPDIR', '$HOME\app' }
)

$mainJar = ($cfg | Where-Object { $_ -like 'app.mainjar=*' } | Select-Object -First 1) -replace '^app\.mainjar=', '' -replace '\$APPDIR[\\/]', ''
$classpath = if ($mainJar) { "`$HOME\app\$mainJar;`$HOME\app\*" } else { '$HOME\app\*' }
$launchLines = @($options) + @('-cp', $classpath, "main=$main")

$outDir = Split-Path -Parent (Resolve-Path -LiteralPath (Split-Path -Parent $Out) -ErrorAction SilentlyContinue)
if (-not $outDir) {
    $outDir = Split-Path -Parent $Out
    if ($outDir) { New-Item -ItemType Directory -Force $outDir | Out-Null }
}

# Build id derived from SHA-256 of the app jars + runtime + splash so identical builds share cache
$sha = [System.Security.Cryptography.SHA256]::Create()
$root = (Resolve-Path $Image).Path.TrimEnd('\') + '\'
$imageFiles = Get-ChildItem $Image -Recurse -File |
    Where-Object { $_.FullName -ne (Join-Path $root 'ditto3D.exe') } |
    Sort-Object FullName

$hashBuilder = New-Object System.IO.MemoryStream
$splashBytes = [IO.File]::ReadAllBytes($Splash)
$hashBuilder.Write($splashBytes, 0, $splashBytes.Length)
foreach ($f in $imageFiles) {
    $rel = $f.FullName.Substring($root.Length).Replace('\', '/')
    $meta = [Text.Encoding]::UTF8.GetBytes("${rel}:$($f.Length):$($f.LastWriteTimeUtc.Ticks);")
    $hashBuilder.Write($meta, 0, $meta.Length)
}
$digest = $sha.ComputeHash($hashBuilder.ToArray())
$hashBuilder.Dispose()
$sha.Dispose()
$shortHash = ([BitConverter]::ToString($digest) -replace '-', '').ToLower().Substring(0, 16)
$buildId = "ditto3D-$Version-$shortHash"

$numeric = (@($Version -split '[^0-9]+' | Where-Object { $_ } | Select-Object -First 4) + @('0', '0', '0', '0'))[0..3] -join '.'
$attributes = @(
    '[assembly: System.Reflection.AssemblyProduct("ditto3D")]',
    '[assembly: System.Reflection.AssemblyTitle("ditto3D")]',
    '[assembly: System.Reflection.AssemblyDescription("ditto3D — Interactive 3D Modeling, Sculpting, UV & PBR Studio")]',
    '[assembly: System.Reflection.AssemblyCompany("isycat")]',
    "[assembly: System.Reflection.AssemblyVersion(`"$numeric`")]",
    "[assembly: System.Reflection.AssemblyFileVersion(`"$numeric`")]",
    "[assembly: System.Reflection.AssemblyInformationalVersion(`"$Version+$shortHash`")]"
) -join "`n"

# Compile the Windows native stub with embedded icon (OpeningCard provides the single unified splash)
$stub = "$Out.stub"

$provider = New-Object Microsoft.CSharp.CSharpCodeProvider
$compile = New-Object System.CodeDom.Compiler.CompilerParameters
$compile.GenerateExecutable = $true
$compile.OutputAssembly = $stub
$compile.ReferencedAssemblies.AddRange(@(
    'System.dll',
    'System.Core.dll',
    'System.Windows.Forms.dll',
    'System.IO.Compression.dll',
    'System.IO.Compression.FileSystem.dll'
))
$compile.CompilerOptions = "/target:winexe /platform:x64 /optimize /win32icon:`"$Icon`""

$sourcePath = Join-Path $PSScriptRoot 'PortableLauncher.cs'
$result = $provider.CompileAssemblyFromSource($compile, [string[]]@([IO.File]::ReadAllText($sourcePath), $attributes))
if ($result.Errors.HasErrors) {
    $result.Errors | ForEach-Object { Write-Error "$_" }
    throw "Failed to compile PortableLauncher.cs"
}

# Build payload zip (app image + splash.png + ditto3D.launch)
$zipPath = "$Out.zip"
Remove-Item $zipPath -ErrorAction SilentlyContinue
$zip = [IO.Compression.ZipFile]::Open($zipPath, 'Create')
try {
    foreach ($f in $imageFiles) {
        $name = $f.FullName.Substring($root.Length).Replace('\', '/')
        [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $f.FullName, $name, 'Optimal')
    }
    [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $Splash, 'app/splash.png', 'Optimal')
    $launchEntry = $zip.CreateEntry('ditto3D.launch')
    $writer = New-Object IO.StreamWriter($launchEntry.Open(), (New-Object Text.UTF8Encoding($false)))
    foreach ($line in $launchLines) { $writer.WriteLine($line) }
    $writer.Dispose()
} finally {
    $zip.Dispose()
}

# Concatenate stub + zip + 80-byte trailer (64-byte id + 8-byte length + 8-byte magic D3DPK001)
$zipLength = (Get-Item $zipPath).Length
$outStream = [IO.File]::Open($Out, 'Create')
try {
    foreach ($part in $stub, $zipPath) {
        $inStream = [IO.File]::OpenRead($part)
        try { $inStream.CopyTo($outStream) } finally { $inStream.Dispose() }
    }
    $idBytes = New-Object byte[] 64
    $rawId = [Text.Encoding]::UTF8.GetBytes($buildId)
    [Array]::Copy($rawId, $idBytes, [Math]::Min(64, $rawId.Length))
    $outStream.Write($idBytes, 0, 64)
    $outStream.Write([BitConverter]::GetBytes([long]$zipLength), 0, 8)
    $magic = [Text.Encoding]::ASCII.GetBytes('D3DPK001')
    $outStream.Write($magic, 0, 8)
} finally {
    $outStream.Dispose()
}

Remove-Item $stub, $zipPath -ErrorAction SilentlyContinue
Write-Output "PACKED $Out ($([int]((Get-Item $Out).Length / 1MB)) MB, build $buildId)"
