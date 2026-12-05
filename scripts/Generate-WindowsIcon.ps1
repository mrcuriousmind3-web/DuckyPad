$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

$sourcePath = Join-Path $PSScriptRoot "..\wwwroot\apple-touch-icon.png"
$iconPath = Join-Path $PSScriptRoot "..\wwwroot\DuckyPad.ico"
$source = [System.Drawing.Bitmap]::FromFile($sourcePath)
$bitmap = New-Object System.Drawing.Bitmap(256, 256, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$graphics = [System.Drawing.Graphics]::FromImage($bitmap)
$pngStream = $null
$icoStream = $null
$writer = $null

try {
    $graphics.Clear([System.Drawing.Color]::FromArgb(11, 18, 32))
    $graphics.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $graphics.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
    $graphics.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $graphics.DrawImage($source, 0, 0, 256, 256)

    $pngStream = New-Object System.IO.MemoryStream
    $bitmap.Save($pngStream, [System.Drawing.Imaging.ImageFormat]::Png)
    $pngBytes = $pngStream.ToArray()

    $icoStream = New-Object System.IO.MemoryStream
    $writer = New-Object System.IO.BinaryWriter($icoStream)
    $writer.Write([UInt16]0)
    $writer.Write([UInt16]1)
    $writer.Write([UInt16]1)
    $writer.Write([Byte]0)
    $writer.Write([Byte]0)
    $writer.Write([Byte]0)
    $writer.Write([Byte]0)
    $writer.Write([UInt16]1)
    $writer.Write([UInt16]32)
    $writer.Write([UInt32]$pngBytes.Length)
    $writer.Write([UInt32]22)
    $writer.Write($pngBytes)
    $writer.Flush()
    [System.IO.File]::WriteAllBytes($iconPath, $icoStream.ToArray())
    Write-Host "Generated DuckyPad Windows app icon: $iconPath"
}
finally {
    if ($writer) { $writer.Dispose() }
    if ($icoStream) { $icoStream.Dispose() }
    if ($pngStream) { $pngStream.Dispose() }
    $graphics.Dispose()
    $bitmap.Dispose()
    $source.Dispose()
}
