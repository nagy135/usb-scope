import AVFoundation
import AppKit
import CoreImage

let mint = NSColor(srgbRed: 0.41, green: 0.91, blue: 0.77, alpha: 1)
let subdued = NSColor(srgbRed: 0.68, green: 0.74, blue: 0.81, alpha: 1)

func label(_ str: String, _ font: NSFont, _ color: NSColor) -> NSTextField {
  let v = NSTextField(labelWithString: str)
  v.font = font
  v.textColor = color
  v.lineBreakMode = .byTruncatingTail
  return v
}

final class Monitor: NSView {
  var frameImage: CGImage? { didSet { needsDisplay = true } }
  var turns = 0 { didSet { needsDisplay = true } }
  var mirror = false { didSet { needsDisplay = true } }
  override var isOpaque: Bool { true }
  override func draw(_ dirty: NSRect) {
    NSColor.black.setFill()
    bounds.fill()
    guard let img = frameImage, let c = NSGraphicsContext.current?.cgContext else { return }
    let w = CGFloat(img.width)
    let h = CGFloat(img.height)
    let swap = turns % 2 == 1
    let scale = min(bounds.width / (swap ? h : w), bounds.height / (swap ? w : h))
    c.saveGState()
    c.translateBy(x: bounds.midX, y: bounds.midY)
    c.scaleBy(x: mirror ? -scale : scale, y: scale)
    c.rotate(by: -CGFloat(turns) * .pi / 2)
    c.interpolationQuality = .high
    c.draw(img, in: CGRect(x: -w / 2, y: -h / 2, width: w, height: h))
    c.restoreGState()
  }
}

final class Player: NSObject, NSApplicationDelegate, AVCaptureVideoDataOutputSampleBufferDelegate {
  let session = AVCaptureSession()
  let queue = DispatchQueue(label: "scope.session", qos: .userInitiated)
  let renderer = CIContext(options: [.cacheIntermediates: false])
  let screen = Monitor()
  let state = label("Waiting", .systemFont(ofSize: 13, weight: .semibold), subdued)
  let stats = label(
    "USB  349c:0411", .monospacedDigitSystemFont(ofSize: 13, weight: .medium), subdued)
  let notice = label(
    "Waiting for camera access…", .systemFont(ofSize: 16, weight: .medium), subdued)
  let pause = NSButton()
  var window: NSWindow!
  var paused = false
  var lastFrame = 0.0, startTime = 0.0
  var count = 0, lastCount = 0
  var lastUpdate = 0.0
  var timer: Timer?

  func configure(_ b: NSButton, _ title: String, _ symbol: String, _ action: Selector) {
    b.title = title
    b.image = NSImage(systemSymbolName: symbol, accessibilityDescription: title)
    b.imagePosition = .imageLeading
    b.imageScaling = .scaleProportionallyDown
    b.bezelStyle = .rounded
    b.controlSize = .large
    b.target = self
    b.action = action
    b.font = .systemFont(ofSize: 13, weight: .medium)
  }
  func applicationDidFinishLaunching(_ notification: Notification) {
    NSApp.setActivationPolicy(.regular)
    NSApp.appearance = NSAppearance(named: .darkAqua)
    let menu = NSMenu()
    let appItem = NSMenuItem()
    menu.addItem(appItem)
    let sub = NSMenu()
    sub.addItem(
      withTitle: "Quit Scope Live", action: #selector(NSApplication.terminate(_:)),
      keyEquivalent: "q")
    appItem.submenu = sub
    NSApp.mainMenu = menu
    window = NSWindow(
      contentRect: NSRect(x: 0, y: 0, width: 800, height: 710),
      styleMask: [.titled, .resizable, .closable, .miniaturizable], backing: .buffered, defer: false
    )
    window.title = "Scope Live   ·   HD camera"
    window.isReleasedWhenClosed = false
    window.contentMinSize = NSSize(width: 540, height: 390)
    window.backgroundColor = NSColor(srgbRed: 0.065, green: 0.10, blue: 0.15, alpha: 1)
    let root = window.contentView!
    let name = label("HD camera", .systemFont(ofSize: 16, weight: .semibold), .white)
    let icon = NSImageView(image: NSApp.applicationIconImage)
    icon.imageScaling = .scaleProportionallyUpOrDown
    icon.widthAnchor.constraint(equalToConstant: 26).isActive = true
    icon.heightAnchor.constraint(equalToConstant: 26).isActive = true
    let header = NSStackView(views: [icon, name, state])
    header.spacing = 12
    let rotate = NSButton()
    let flip = NSButton()
    let close = NSButton()
    configure(pause, "Freeze", "pause.fill", #selector(freeze))
    configure(rotate, "Rotate", "rotate.right", #selector(turn))
    configure(
      flip, "Mirror", "arrow.left.and.right.righttriangle.left.righttriangle.right",
      #selector(mirror))
    configure(close, "Stop", "stop.fill", #selector(stop))
    pause.keyEquivalent = " "
    pause.isEnabled = false
    let controls = NSStackView(views: [pause, rotate, flip, close])
    controls.spacing = 10
    for v in [screen, header, stats, controls, notice] as [NSView] {
      v.translatesAutoresizingMaskIntoConstraints = false
      root.addSubview(v)
    }
    notice.alignment = .center
    notice.maximumNumberOfLines = 4
    notice.lineBreakMode = .byWordWrapping
    NSLayoutConstraint.activate([
      header.leadingAnchor.constraint(equalTo: root.leadingAnchor, constant: 18),
      header.topAnchor.constraint(equalTo: root.topAnchor, constant: 10),
      stats.trailingAnchor.constraint(equalTo: root.trailingAnchor, constant: -18),
      stats.centerYAnchor.constraint(equalTo: header.centerYAnchor),
      stats.leadingAnchor.constraint(greaterThanOrEqualTo: header.trailingAnchor, constant: 8),
      screen.topAnchor.constraint(equalTo: root.topAnchor, constant: 46),
      screen.leadingAnchor.constraint(equalTo: root.leadingAnchor),
      screen.trailingAnchor.constraint(equalTo: root.trailingAnchor),
      screen.bottomAnchor.constraint(equalTo: root.bottomAnchor, constant: -64),
      controls.centerXAnchor.constraint(equalTo: root.centerXAnchor),
      controls.centerYAnchor.constraint(equalTo: root.bottomAnchor, constant: -32),
      notice.centerXAnchor.constraint(equalTo: screen.centerXAnchor),
      notice.centerYAnchor.constraint(equalTo: screen.centerYAnchor),
      notice.widthAnchor.constraint(equalTo: screen.widthAnchor, constant: -40),
    ])
    if let visible = NSScreen.main?.visibleFrame {
      let h = min(710, visible.height - 70)
      window.setContentSize(NSSize(width: max(560, (h - 110) * 4 / 3), height: h))
    }
    window.center()
    window.makeKeyAndOrderFront(nil)
    NSApp.activate(ignoringOtherApps: true)
    AVCaptureDevice.requestAccess(for: .video) { granted in
      if granted {
        self.queue.async { self.start() }
      } else {
        self.fail("Allow camera access for Scope Live in System Settings, then reopen the player.")
      }
    }
  }

  func fail(_ message: String) {
    DispatchQueue.main.async {
      self.timer?.invalidate()
      self.state.stringValue = "Offline"
      self.state.textColor = subdued
      self.screen.frameImage = nil
      self.notice.stringValue = message
      self.notice.isHidden = false
      self.pause.isEnabled = false
    }
  }
  func start() {
    let discovery = AVCaptureDevice.DiscoverySession(
      deviceTypes: [.external], mediaType: .video, position: .unspecified)
    guard let d = discovery.devices.first(where: { $0.uniqueID.lowercased().hasSuffix("349c0411") })
    else {
      fail("Connect the USB probe (349c:0411) and reopen Scope Live.")
      return
    }
    do {
      let input = try AVCaptureDeviceInput(device: d)
      guard session.canAddInput(input) else {
        fail("The USB camera is unavailable.")
        return
      }
      session.addInput(input)
      if session.canSetSessionPreset(.vga640x480) { session.sessionPreset = .vga640x480 }
      let output = AVCaptureVideoDataOutput()
      output.alwaysDiscardsLateVideoFrames = true
      output.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
      output.setSampleBufferDelegate(self, queue: .main)
      guard session.canAddOutput(output) else {
        fail("Cannot open USB video output.")
        return
      }
      session.addOutput(output)
      session.startRunning()
      DispatchQueue.main.async { [self] in
        if count == 0 { notice.stringValue = "Waiting for frames from the USB camera…" }
        self.startTime = ProcessInfo.processInfo.systemUptime
        self.timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
          self?.updateStatus()
        }
      }
    } catch { fail(error.localizedDescription) }
  }
  func captureOutput(
    _ output: AVCaptureOutput, didOutput sample: CMSampleBuffer,
    from connection: AVCaptureConnection
  ) {
    guard let buffer = CMSampleBufferGetImageBuffer(sample) else { return }
    let now = ProcessInfo.processInfo.systemUptime
    lastFrame = now
    count += 1
    if paused { return }
    let image = CIImage(cvPixelBuffer: buffer)
    guard let frame = renderer.createCGImage(image, from: image.extent) else { return }
    screen.frameImage = frame
    notice.isHidden = true
    pause.isEnabled = true
    if count == 1 || state.stringValue == "No signal" {
      state.stringValue = "●  Live"
      state.textColor = mint
      lastUpdate = now
      lastCount = count
    }
  }
  func updateStatus() {
    let now = ProcessInfo.processInfo.systemUptime
    if now - max(startTime, lastFrame) > 3 {
      state.stringValue = "No signal"
      state.textColor = .systemOrange
      if !paused {
        screen.frameImage = nil
        notice.stringValue = "No USB frames. Reconnect the probe and reopen Scope Live."
        notice.isHidden = false
      }
      stats.stringValue = "USB  349c:0411"
      return
    }
    guard let im = screen.frameImage, now - lastUpdate >= 1 else { return }
    let fps = Double(count - lastCount) / (now - lastUpdate)
    lastUpdate = now
    lastCount = count
    let text = String(format: "349c:0411    %d × %d    %.1f fps", im.width, im.height, fps)
    stats.stringValue = text
    if !paused {
      state.stringValue = "●  Live"
      state.textColor = mint
    }
  }
  @objc func freeze() {
    paused.toggle()
    configure(
      pause, paused ? "Resume" : "Freeze", paused ? "play.fill" : "pause.fill", #selector(freeze))
    state.stringValue = paused ? "Frozen" : "●  Live"
    state.textColor = paused ? .systemOrange : mint
  }
  @objc func turn() { screen.turns = (screen.turns + 1) % 4 }
  @objc func mirror(_ sender: NSButton) {
    screen.mirror.toggle()
    sender.contentTintColor = screen.mirror ? mint : nil
  }
  @objc func stop() { window.close() }
  func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }
  func applicationWillTerminate(_ notification: Notification) {
    timer?.invalidate()
    session.stopRunning()
  }
}
let app = NSApplication.shared
let player = Player()
app.delegate = player
app.run()
