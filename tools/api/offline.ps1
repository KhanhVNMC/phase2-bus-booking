$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$jar = Join-Path $root 'target/busbooking-1.0-SNAPSHOT.jar'
if (!(Test-Path $jar)) { throw 'Run mvn package first.' }
$archive = [IO.Compression.ZipFile]::OpenRead($jar)
function Read-BookingAsset([string] $name) {
    $entries = @($archive.Entries | Where-Object { $_.FullName -like "META-INF/resources/webjars/swagger-ui/*/$name" })
    if ($entries.Count -ne 1) { throw "Expected one WebJar asset: $name" }
    $reader = [IO.StreamReader]::new($entries[0].Open())
    try { return $reader.ReadToEnd() } finally { $reader.Dispose() }
}
try {
    $css = Read-BookingAsset 'swagger-ui.css'
    $js = (Read-BookingAsset 'swagger-ui-bundle.js').Replace('</script', '<\/script')
} finally { $archive.Dispose() }
$spec = [IO.File]::ReadAllText((Join-Path $root 'docs/openapi.json')).Replace('<','\u003c')
$html = @"
<!doctype html>
<html lang="en"><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; font-src data:;">
<title>Bus Booking API | Offline</title>
<style>$css
.swagger-ui .auth-wrapper, .swagger-ui .authorization__btn {display:none}
</style></head>
<body><div id="swagger-ui"></div>
<script>
$js
</script>
<script>
SwaggerUIBundle({
  dom_id: '#swagger-ui',
  spec: $spec,
  supportedSubmitMethods: [],
  validatorUrl: null,
  deepLinking: true,
  filter: true
});
</script></body></html>
"@
$output = Join-Path $root 'target/BusBooking-API.html'
[IO.File]::WriteAllText($output, $html, [Text.UTF8Encoding]::new($false))
Write-Output $output
