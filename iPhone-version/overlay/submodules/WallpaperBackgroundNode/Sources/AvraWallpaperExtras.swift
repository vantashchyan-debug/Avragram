import Foundation
import UIKit
import AVFoundation
import ImageIO
import Display

/// Avragram: what is drawn over the Telegram wallpaper and under the messages: a looping MP4
/// (live wallpaper), a shuffle of your photos, and the theme's live background (particles).
/// Settings come from UserDefaults "avra.wall" (a dictionary written by Avragram → theme ⚙︎ → Wallpaper)
/// and "avra.anim.background"; files live in Application Support/avra_wall.
final class AvraWallpaperExtrasView: UIView {
    static let changedNotification = Notification.Name("AvraWallpaperChanged")
    static let nextPhotoNotification = Notification.Name("AvraWallpaperNextPhoto")

    private var settings: [String: Any] = [:]
    private var mode = "none"

    private var playerLayer: AVPlayerLayer?
    private var player: AVQueuePlayer?
    private var looper: AVPlayerLooper?
    private var videoName = ""
    private let dimView = UIView()
    private var blurView: UIVisualEffectView?

    private let photoLayer = CALayer()
    private var photoNames: [String] = []
    private var photoTimer: Timer?

    private var appActive = true
    private var particleKind = "none"
    private var particleLayers: [CALayer] = []
    private var displayLink: CADisplayLink?
    var accentColor: UIColor = .white
    var isDark = false

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.isUserInteractionEnabled = false
        self.clipsToBounds = true
        self.photoLayer.contentsGravity = .resizeAspectFill
        self.photoLayer.masksToBounds = true
        self.photoLayer.isHidden = true
        self.layer.addSublayer(self.photoLayer)
        self.dimView.backgroundColor = .black
        self.dimView.alpha = 0.0
        self.addSubview(self.dimView)

        let center = NotificationCenter.default
        center.addObserver(self, selector: #selector(self.reload), name: AvraWallpaperExtrasView.changedNotification, object: nil)
        center.addObserver(self, selector: #selector(self.nextPhoto), name: AvraWallpaperExtrasView.nextPhotoNotification, object: nil)
        center.addObserver(self, selector: #selector(self.updatePlayback), name: Notification.Name.NSProcessInfoPowerStateDidChange, object: nil)
        center.addObserver(self, selector: #selector(self.updatePlayback), name: UIDevice.batteryLevelDidChangeNotification, object: nil)
        center.addObserver(self, selector: #selector(self.appBecameActive), name: UIApplication.didBecomeActiveNotification, object: nil)
        center.addObserver(self, selector: #selector(self.appResigned), name: UIApplication.willResignActiveNotification, object: nil)
        self.reload()
    }

    required init?(coder: NSCoder) {
        preconditionFailure()
    }

    deinit {
        NotificationCenter.default.removeObserver(self)
        self.displayLink?.invalidate()
        self.photoTimer?.invalidate()
    }

    private static var directory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("avra_wall", isDirectory: true)
    }

    private func double(_ key: String, _ fallback: Double) -> Double {
        return (self.settings[key] as? NSNumber)?.doubleValue ?? fallback
    }

    private func string(_ key: String, _ fallback: String) -> String {
        return self.settings[key] as? String ?? fallback
    }

    private func bool(_ key: String, _ fallback: Bool) -> Bool {
        return (self.settings[key] as? NSNumber)?.boolValue ?? fallback
    }

    @objc private func reload() {
        self.settings = UserDefaults.standard.dictionary(forKey: "avra.wall") ?? [:]
        self.mode = self.string("mode", "none")

        // video
        let video = self.mode == "video" ? self.string("video", "") : ""
        if video != self.videoName {
            self.videoName = video
            self.looper = nil
            self.player?.pause()
            self.player = nil
            self.playerLayer?.removeFromSuperlayer()
            self.playerLayer = nil
            if !video.isEmpty {
                let url = AvraWallpaperExtrasView.directory.appendingPathComponent(video)
                if FileManager.default.fileExists(atPath: url.path) {
                    let item = AVPlayerItem(url: url)
                    let player = AVQueuePlayer()
                    player.isMuted = true
                    player.preventsDisplaySleepDuringVideoPlayback = false
                    self.looper = AVPlayerLooper(player: player, templateItem: item)
                    let layer = AVPlayerLayer(player: player)
                    self.layer.insertSublayer(layer, at: 0)
                    self.player = player
                    self.playerLayer = layer
                }
            }
        }
        self.playerLayer?.videoGravity = self.string("fill", "fill") == "fit" ? .resizeAspect : .resizeAspectFill

        // dim and blur (video and photos)
        let covering = self.mode != "none"
        self.dimView.alpha = covering ? CGFloat(max(0.0, min(0.8, self.double("dim", 0.0)))) : 0.0
        let blur = covering ? max(0.0, min(1.0, self.double("blur", 0.0))) : 0.0
        if blur > 0.01 {
            if self.blurView == nil {
                let blurView = UIVisualEffectView(effect: UIBlurEffect(style: .regular))
                self.insertSubview(blurView, belowSubview: self.dimView)
                self.blurView = blurView
            }
            self.blurView?.alpha = CGFloat(blur)
        } else {
            self.blurView?.removeFromSuperview()
            self.blurView = nil
        }

        // photos
        self.photoNames = self.mode == "photos" ? ((self.settings["photos"] as? [String]) ?? []) : []
        self.photoLayer.isHidden = self.photoNames.isEmpty
        if !self.photoNames.isEmpty {
            self.showPhoto(index: UserDefaults.standard.integer(forKey: "avra.wall.photoIndex"), animated: false)
        } else {
            self.photoLayer.contents = nil
        }

        // particles
        let kind = UserDefaults.standard.string(forKey: "avra.anim.background") ?? "none"
        if kind != self.particleKind {
            self.particleKind = kind
            for layer in self.particleLayers {
                layer.removeFromSuperlayer()
            }
            self.particleLayers = []
            for _ in 0 ..< AvraParticleMath.layerCount(kind) {
                let layer: CALayer
                if kind == "matrix" {
                    let text = CATextLayer()
                    text.fontSize = 12.0
                    text.contentsScale = UIScreen.main.scale
                    text.alignmentMode = .center
                    layer = text
                } else {
                    layer = CALayer()
                }
                self.layer.addSublayer(layer)
                self.particleLayers.append(layer)
            }
        }

        self.setNeedsLayout()
        self.updatePlayback()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        self.updatePlayback()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        self.playerLayer?.frame = self.bounds
        self.photoLayer.frame = self.bounds
        self.dimView.frame = self.bounds
        self.blurView?.frame = self.bounds
        CATransaction.commit()
    }

    /// Plays only while on screen and the app is active; stops in Low Power Mode / low battery when asked.
    @objc private func appBecameActive() {
        self.appActive = true
        self.updatePlayback()
    }

    @objc private func appResigned() {
        self.appActive = false
        self.updatePlayback()
    }

    @objc private func updatePlayback() {
        let active = self.window != nil && self.appActive
        let lowPower = ProcessInfo.processInfo.isLowPowerModeEnabled
        UIDevice.current.isBatteryMonitoringEnabled = true
        let battery = UIDevice.current.batteryLevel
        let lowBattery = battery >= 0.0 && battery < 0.2 && UIDevice.current.batteryState != .charging
        var paused = !active
        if self.bool("pauseLowPower", true) && lowPower {
            paused = true
        }
        if self.bool("pauseBattery", true) && lowBattery {
            paused = true
        }

        if let player = self.player {
            if paused {
                player.pause()
            } else {
                player.rate = Float(max(0.25, min(2.0, self.double("speed", 1.0))))
            }
        }

        let particles = !self.particleLayers.isEmpty && !paused
        if particles && self.displayLink == nil {
            let link = CADisplayLink(target: self, selector: #selector(self.tick))
            link.preferredFramesPerSecond = 30
            link.add(to: .main, forMode: .common)
            self.displayLink = link
        } else if !particles {
            self.displayLink?.invalidate()
            self.displayLink = nil
        }

        let timer = self.mode == "photos" && self.photoNames.count > 1 && !paused && self.string("trigger", "tap") != "tap"
        if timer && self.photoTimer == nil {
            let interval = max(10.0, self.double("interval", 900.0))
            self.photoTimer = Timer.scheduledTimer(withTimeInterval: interval, repeats: true, block: { [weak self] _ in
                self?.nextPhoto()
            })
        } else if !timer {
            self.photoTimer?.invalidate()
            self.photoTimer = nil
        }
    }

    @objc private func tick() {
        let t = CACurrentMediaTime()
        let items = AvraParticleMath.particles(kind: self.particleKind, t: t, size: self.bounds.size, accent: self.accentColor, dark: self.isDark)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        for (i, item) in items.enumerated() where i < self.particleLayers.count {
            let layer = self.particleLayers[i]
            layer.frame = item.rect
            switch item.shape {
            case .circle:
                layer.backgroundColor = item.color.cgColor
                layer.cornerRadius = item.rect.height / 2.0
            case .petal:
                layer.backgroundColor = item.color.cgColor
                layer.cornerRadius = item.rect.height / 2.0
                layer.transform = CATransform3DMakeRotation(CGFloat(sin(t + Double(i))) * 0.8, 0.0, 0.0, 1.0)
            case let .glyph(text):
                if let textLayer = layer as? CATextLayer {
                    textLayer.string = text
                    textLayer.foregroundColor = item.color.cgColor
                }
            }
        }
        CATransaction.commit()
    }

    // MARK: photos

    @objc func nextPhoto() {
        guard self.mode == "photos", self.photoNames.count > 1 else {
            return
        }
        let current = UserDefaults.standard.integer(forKey: "avra.wall.photoIndex")
        var next = (current + 1) % self.photoNames.count
        if self.string("order", "random") == "random" {
            next = Int.random(in: 0 ..< self.photoNames.count - 1)
            if next >= current % self.photoNames.count {
                next += 1
            }
        }
        UserDefaults.standard.set(next, forKey: "avra.wall.photoIndex")
        self.showPhoto(index: next, animated: self.string("transition", "fade") == "fade")
    }

    private func showPhoto(index: Int, animated: Bool) {
        guard !self.photoNames.isEmpty else {
            return
        }
        let name = self.photoNames[((index % self.photoNames.count) + self.photoNames.count) % self.photoNames.count]
        let url = AvraWallpaperExtrasView.directory.appendingPathComponent(name)
        let maxSide = max(UIScreen.main.bounds.width, UIScreen.main.bounds.height) * UIScreen.main.scale
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let source = CGImageSourceCreateWithURL(url as CFURL, nil) else {
                return
            }
            let options: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: maxSide
            ]
            guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else {
                return
            }
            DispatchQueue.main.async {
                guard let self else {
                    return
                }
                if animated {
                    let fade = CATransition()
                    fade.type = .fade
                    fade.duration = 0.6
                    self.photoLayer.add(fade, forKey: "contents")
                }
                self.photoLayer.contents = image
            }
        }
    }
}
