param(
    [string]$MinecraftDir = (Join-Path $env:APPDATA '.minecraft'),
    [string]$JdkBin = (Split-Path (Get-Command javac.exe -ErrorAction Stop).Source)
)

$ErrorActionPreference = 'Stop'
$version = '26.3'
$loaderVersion = '0.19.5'
$build = Join-Path $PSScriptRoot 'build'
$classes = Join-Path $build ("classes-" + [guid]::NewGuid().ToString("N"))
$libs = Join-Path $build 'libs'
$mc = Join-Path $MinecraftDir "versions/$version/$version.jar"
$manifest = Get-Content -Raw -LiteralPath (Join-Path $MinecraftDir "versions/$version/$version.json") | ConvertFrom-Json
$loader = Get-Content -Raw -LiteralPath (Join-Path $MinecraftDir "versions/fabric-loader-$loaderVersion-$version/fabric-loader-$loaderVersion-$version.json") | ConvertFrom-Json
$iris = Join-Path $MinecraftDir 'mods/iris-fabric-1.11.7+mc26.3.jar'
$api = Join-Path $MinecraftDir 'mods/fabric-api-0.165.0+26.3.jar'
$null = New-Item -ItemType Directory -Force -Path $classes, $libs
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apiZip = [IO.Compression.ZipFile]::OpenRead($api)
try {
    $keyMapping = $apiZip.Entries | Where-Object { $_.Name -like 'fabric-key-mapping-api-v1-*.jar' }
    $keyMappingJar = Join-Path $build $keyMapping.Name
    [IO.Compression.ZipFileExtensions]::ExtractToFile($keyMapping, $keyMappingJar, $true)
} finally {
    $apiZip.Dispose()
}
$classpath = @($mc, $iris, $keyMappingJar)
foreach ($library in $manifest.libraries) {
    if ($library.downloads.artifact.path) {
        $file = Join-Path $MinecraftDir ("libraries/" + $library.downloads.artifact.path)
        if (Test-Path -LiteralPath $file) {
            $classpath += $file
        }
    }
}
foreach ($library in $loader.libraries) {
    $group, $artifact, $revision = $library.name.Split(':')
    $classpath += Join-Path $MinecraftDir ("libraries/" + $group.Replace('.', '/') + "/$artifact/$revision/$artifact-$revision.jar")
}
foreach ($file in $classpath) {
    if (!(Test-Path -LiteralPath $file)) {
        throw "Missing installed dependency: $file"
    }
}
$sources = Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src/main/java') -Recurse -Filter '*.java'
function Arg([string]$Value) {
    return '"' + $Value.Replace('\', '/') + '"'
}
$argsFile = Join-Path $classes 'javac.args'
$argsLines = @('-encoding', 'UTF-8', '--release', '25', '-proc:none', '-classpath',
    (Arg ($classpath -join ';')), '-d', (Arg $classes))
$argsLines += $sources | ForEach-Object { Arg $_.FullName }
[IO.File]::WriteAllLines($argsFile, [string[]]$argsLines, [Text.UTF8Encoding]::new($false))
& (Join-Path $JdkBin 'javac.exe') "@$argsFile"
if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)" }
Remove-Item -LiteralPath $argsFile
$metadata = Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'src/main/resources/fabric.mod.json') | ConvertFrom-Json
$jar = Join-Path $libs ("framepress-" + $metadata.version + ".jar")
& (Join-Path $JdkBin 'jar.exe') --create --file $jar -C $classes . -C (Join-Path $PSScriptRoot 'src/main/resources') .
if ($LASTEXITCODE -ne 0) { throw "jar failed ($LASTEXITCODE)" }
Get-Item -LiteralPath $jar
