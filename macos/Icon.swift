import AppKit

// Draw directly at each Finder and Dock resolution on a 1024-unit grid.
func color(_ hex: Int, alpha: CGFloat = 1) -> NSColor {
  func channel(_ shift: Int) -> CGFloat { CGFloat((hex >> shift) & 255) / 255 }
  return NSColor(srgbRed: channel(16), green: channel(8), blue: channel(0), alpha: alpha)
}

func render(_ pixels: Int) -> Data {
  let bitmap = NSBitmapImageRep(
    bitmapDataPlanes: nil, pixelsWide: pixels, pixelsHigh: pixels,
    bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
    colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
  let context = NSGraphicsContext(bitmapImageRep: bitmap)!
  NSGraphicsContext.saveGraphicsState()
  NSGraphicsContext.current = context
  defer { NSGraphicsContext.restoreGraphicsState() }
  let scale = CGFloat(pixels) / 1024
  context.cgContext.scaleBy(x: scale, y: scale)

  func circle(_ radius: CGFloat, _ x: CGFloat = 512, _ y: CGFloat = 512) -> NSBezierPath {
    NSBezierPath(
      ovalIn: NSRect(x: x - radius, y: y - radius, width: 2 * radius, height: 2 * radius))
  }
  func gradient(_ path: NSBezierPath, _ colors: [Int], _ angle: CGFloat = -70) {
    NSGradient(colors: colors.map { color($0) })!.draw(in: path, angle: angle)
  }
  func glow(_ path: NSBezierPath, _ tint: Int, _ blur: CGFloat, _ dy: CGFloat = 0) {
    NSGraphicsContext.saveGraphicsState()
    let shadow = NSShadow()
    shadow.shadowColor = color(tint, alpha: 0.65)
    shadow.shadowBlurRadius = blur * scale
    shadow.shadowOffset = NSSize(width: 0, height: dy * scale)
    shadow.set()
    color(tint).setFill()
    path.fill()
    NSGraphicsContext.restoreGraphicsState()
  }

  let tile = NSBezierPath(
    roundedRect: NSRect(x: 100, y: 100, width: 824, height: 824),
    xRadius: 186, yRadius: 186)
  glow(tile, 0x020815, 28, -11)
  gradient(tile, [0x345467, 0x142A40, 0x061021])
  color(0xbfebff, alpha: 0.22).setStroke()
  tile.lineWidth = 5
  tile.stroke()

  // Machined outer rim and illuminated inspection ring.
  glow(circle(340), 0x020917, 24, -12)
  gradient(circle(340), [0x86aec2, 0x344c61, 0x0b1626, 0x48677a], -55)
  gradient(circle(328), [0x0a1525, 0x1d3c4d])
  gradient(circle(302), [0xc1ffef, 0x67f1cf, 0x26afaf])
  gradient(circle(252), [0x030f20, 0x152637, 0x07121d])
  if pixels >= 48 {
    for step in 0..<6 {
      let a = CGFloat(step) * .pi / 3 + .pi / 2
      let led = circle(18, 512 + 277 * cos(a), 512 + 277 * sin(a))
      glow(led, 0xc0fff6, 15)
      color(0xf6fffe).setFill()
      led.fill()
    }
    gradient(circle(218), [0x355d7a, 0x0e1728, 0x46647d], -55)
    gradient(circle(209), [0x031021, 0x010914])
  }
  // Recessed optical glass, with reflected light on opposite edges.
  gradient(circle(185), [0x4bd8e1, 0x1c7194, 0x0c244e, 0x4b51a0, 0x7ae2ea], -63)
  gradient(circle(148), [0x214663, 0x080e21, 0x15224a])
  gradient(circle(106), [0x081020, 0x010514])
  gradient(circle(43, 448, 593), [0xffffff, 0x9de8fe])
  gradient(circle(17, 519, 633), [0xe8feff, 0x62c5db])
  return bitmap.representation(using: .png, properties: [:])!
}

let output = URL(fileURLWithPath: CommandLine.arguments[1], isDirectory: true)
for size in [16, 32, 128, 256, 512] {
  for scale in [1, 2] {
    let name = "icon_\(size)x\(size)" + (scale == 2 ? "@2x" : "") + ".png"
    try render(size * scale).write(to: output.appendingPathComponent(name))
  }
}
