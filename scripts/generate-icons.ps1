<#
Draws the Revenant app icon: the ghost mascot (same geometry as ui/.../components/Ghost.kt)
on a dark rounded tile. Writes the desktop window icon, a PNG for Linux packages and a
multi size ICO for Windows installers. Run from the repository root:

    powershell -ExecutionPolicy Bypass -File scripts/generate-icons.ps1

The Android icon is a vector drawable and does not come from this script.
#>
Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $PSScriptRoot
$resources = Join-Path $root 'apps/desktop/src/main/resources'
$icons = Join-Path $root 'apps/desktop/icons'
New-Item -ItemType Directory -Force $resources, $icons | Out-Null

function New-Color([string]$hex, [int]$alpha = 255) {
    $v = [Convert]::ToInt32($hex, 16)
    [System.Drawing.Color]::FromArgb($alpha, ($v -shr 16) -band 255, ($v -shr 8) -band 255, $v -band 255)
}

function Add-Quad($path, $p0, $q, $p2) {
    # GDI+ only has cubic curves, so lift the quadratic to a cubic.
    $c1 = [System.Drawing.PointF]::new($p0.X + 2 / 3 * ($q.X - $p0.X), $p0.Y + 2 / 3 * ($q.Y - $p0.Y))
    $c2 = [System.Drawing.PointF]::new($p2.X + 2 / 3 * ($q.X - $p2.X), $p2.Y + 2 / 3 * ($q.Y - $p2.Y))
    $path.AddBezier($p0, $c1, $c2, $p2)
}

function New-IconBitmap([int]$size) {
    $bmp = New-Object System.Drawing.Bitmap $size, $size, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'
    $g.Clear([System.Drawing.Color]::Transparent)

    # Tile
    $radius = $size * 0.225
    $tile = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $radius * 2
    $tile.AddArc(0, 0, $d, $d, 180, 90)
    $tile.AddArc($size - $d, 0, $d, $d, 270, 90)
    $tile.AddArc($size - $d, $size - $d, $d, $d, 0, 90)
    $tile.AddArc(0, $size - $d, $d, $d, 90, 90)
    $tile.CloseFigure()
    $rect = [System.Drawing.RectangleF]::new(0, 0, $size, $size)
    $fill = New-Object System.Drawing.Drawing2D.LinearGradientBrush $rect, (New-Color '241F33'), (New-Color '0B0A10'), 90
    $g.FillPath($fill, $tile)

    # Glow behind the ghost
    $g.SetClip($tile)
    $glow = New-Object System.Drawing.Drawing2D.GraphicsPath
    $gr = $size * 0.46
    $glow.AddEllipse($size / 2 - $gr, $size / 2 - $gr, $gr * 2, $gr * 2)
    $pgb = New-Object System.Drawing.Drawing2D.PathGradientBrush $glow
    $pgb.CenterColor = New-Color '7CF5C4' 90
    $pgb.SurroundColors = @((New-Color '7CF5C4' 0))
    $g.FillPath($pgb, $glow)
    $g.ResetClip()

    # Ghost body. Unit square coordinates from Ghost.kt, scaled to fill the tile.
    $k = $size * 1.1
    $ox = $size / 2 - 0.5 * $k
    $oy = $size / 2 - 0.53 * $k
    function P($u, $v) { [System.Drawing.PointF]::new($ox + $k * $u, $oy + $k * $v) }
    $left = 0.2; $right = 0.8; $top = 0.14; $bottom = 0.86; $wave = 0.06
    $body = New-Object System.Drawing.Drawing2D.GraphicsPath
    $body.AddArc($ox + $k * $left, $oy + $k * $top, $k * ($right - $left), $k * ($right - $left), 180, 180)
    $body.AddLine((P $right ($top + ($right - $left) / 2)), (P $right $bottom))
    $step = ($right - $left) / 4
    for ($i = 0; $i -lt 4; $i++) {
        $x0 = $right - $i * $step
        $dip = if ($i % 2 -eq 0) { $wave } else { -$wave / 2 }
        Add-Quad $body (P $x0 $bottom) (P ($x0 - $step / 2) ($bottom + $dip)) (P ($x0 - $step) $bottom)
    }
    $body.CloseFigure()
    $g.FillPath((New-Object System.Drawing.SolidBrush (New-Color '7CF5C4')), $body)

    # Eyes
    $eyeY = $top + ($right - $left) * 0.55
    $er = 0.065 * $k
    $eye = New-Object System.Drawing.SolidBrush (New-Color '0B0A10')
    foreach ($u in 0.38, 0.62) {
        $c = P $u $eyeY
        $g.FillEllipse($eye, $c.X - $er, $c.Y - $er, $er * 2, $er * 2)
    }
    $g.Dispose()
    return $bmp
}

function Get-PngBytes($bmp) {
    $ms = New-Object System.IO.MemoryStream
    $bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
    return , $ms.ToArray()
}

# PNGs
$big = New-IconBitmap 512
$big.Save((Join-Path $resources 'icon.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$big.Save((Join-Path $icons 'revenant.png'), [System.Drawing.Imaging.ImageFormat]::Png)

# ICO with PNG compressed frames
$sizes = 16, 24, 32, 48, 64, 128, 256
$frames = foreach ($s in $sizes) { , (Get-PngBytes (New-IconBitmap $s)) }
$out = New-Object System.IO.MemoryStream
$w = New-Object System.IO.BinaryWriter $out
$w.Write([uint16]0); $w.Write([uint16]1); $w.Write([uint16]$sizes.Count)
$offset = 6 + 16 * $sizes.Count
for ($i = 0; $i -lt $sizes.Count; $i++) {
    $s = $sizes[$i]
    $dim = if ($s -ge 256) { 0 } else { $s }
    $w.Write([byte]$dim); $w.Write([byte]$dim); $w.Write([byte]0); $w.Write([byte]0)
    $w.Write([uint16]1); $w.Write([uint16]32)
    $w.Write([uint32]$frames[$i].Length); $w.Write([uint32]$offset)
    $offset += $frames[$i].Length
}
foreach ($f in $frames) { $w.Write($f) }
$w.Flush()
[System.IO.File]::WriteAllBytes((Join-Path $icons 'revenant.ico'), $out.ToArray())
Write-Host "Wrote icons to $resources and $icons"
