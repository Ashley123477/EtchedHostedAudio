param()
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$image = [Drawing.Bitmap]::new(800,800)
$canvas = [Drawing.Graphics]::FromImage($image)
$canvas.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
$canvas.ScaleTransform(2,2)
$dark = [Drawing.ColorTranslator]::FromHtml('#12252B')
$teal = [Drawing.ColorTranslator]::FromHtml('#64D8BF')
$gold = [Drawing.ColorTranslator]::FromHtml('#FFD37B')
$canvas.Clear($dark)
$discBrush = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#203D44'))
$ringPen = [Drawing.Pen]::new($teal,8)
$groovePen = [Drawing.Pen]::new([Drawing.ColorTranslator]::FromHtml('#355E65'),3)
$goldPen = [Drawing.Pen]::new($gold,12)
$goldPen.StartCap = $goldPen.EndCap = [Drawing.Drawing2D.LineCap]::Round
$tealBrush = [Drawing.SolidBrush]::new($teal)
$goldBrush = [Drawing.SolidBrush]::new($gold)
$canvas.FillEllipse($discBrush,44,49,244,244)
$canvas.DrawEllipse($ringPen,44,49,244,244)
foreach ($diameter in @(204,164,124)) { $canvas.DrawEllipse($groovePen,166-$diameter/2,171-$diameter/2,$diameter,$diameter) }
$canvas.FillEllipse($tealBrush,128,133,76,76)
$canvas.FillEllipse($discBrush,155,160,22,22)
$canvas.DrawBezier($goldPen,286,78,345,89,359,147,337,198)
$canvas.FillPolygon($goldBrush,[Drawing.Point[]]@([Drawing.Point]::new(320,179),[Drawing.Point]::new(335,220),[Drawing.Point]::new(363,186)))
$canvas.FillRectangle($tealBrush,233,241,119,90)
$canvas.FillRectangle($discBrush,241,249,103,74)
foreach ($y in @(259,280,301)) {
 $canvas.FillRectangle($tealBrush,252,$y,60,8)
 $canvas.FillEllipse($goldBrush,325,$y,8,8)
}
$canvas.DrawLine($ringPen,60,337,193,337)
$small = [Drawing.Bitmap]::new(400,400)
$resize = [Drawing.Graphics]::FromImage($small)
$resize.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$resize.DrawImage($image,0,0,400,400)
try { $small.Save((Join-Path $PSScriptRoot 'etched-hosted-audio-400.png'),[Drawing.Imaging.ImageFormat]::Png) }
finally { $resize.Dispose(); $small.Dispose(); $canvas.Dispose(); $image.Dispose(); $discBrush.Dispose(); $ringPen.Dispose(); $groovePen.Dispose(); $goldPen.Dispose(); $tealBrush.Dispose(); $goldBrush.Dispose() }
