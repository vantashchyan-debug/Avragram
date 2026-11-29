import Foundation
import UIKit
import AVFoundation

/// The time-stop scene on check (short) and mate (full), same as on Android: the world turns violet, the
/// attacking king leaps off the board with a golden spirit, roars and drops a road roller on the other king.
/// Drawn here with Core Graphics; sounds are bundled chess_ts_*.m4a (synthesised, no samples).
final class AvraTimeStop: UIView {
    private static var current: AvraTimeStop?
    private static var players: [AVAudioPlayer] = []

    static var isRunning: Bool { current != nil }

    static func cancel() { current?.finish() }

    /// - Parameters: points are in window coordinates; `cell` is the square size.
    static func play(king: CGPoint, target: CGPoint, cell: CGFloat, kingPiece: Int, mate: Bool,
                     hide: @escaping (Bool) -> Void, onEnd: @escaping () -> Void) {
        cancel()
        guard let window = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
                .flatMap({ $0.windows }).first(where: { $0.isKeyWindow }) else { onEnd(); return }
        let v = AvraTimeStop(frame: window.bounds, king: king, target: target, cell: cell, kingPiece: kingPiece, mate: mate)
        v.hide = hide
        v.onEnd = onEnd
        current = v
        window.addSubview(v.tint)
        window.addSubview(v)
        v.start()
    }

    private static func sound(_ name: String) {
        guard AvraChessStyle.sound > 0, let url = Bundle.main.url(forResource: "chess_ts_" + name, withExtension: "m4a") else { return }
        try? AVAudioSession.sharedInstance().setCategory(.ambient, options: [.mixWithOthers])
        if let p = try? AVAudioPlayer(contentsOf: url) {
            p.play()
            players.append(p)
            if players.count > 6 { players.removeFirst() }
        }
    }

    // timeline, seconds
    private let tStop: Double = 1.0
    private let tJump, tWry, tRoller, tImpact, tResume, tEnd: Double

    private let kingPt, targetPt: CGPoint
    private let cell: CGFloat
    private let kingPiece: Int
    private let mate: Bool
    private var hide: ((Bool) -> Void)?
    private var onEnd: (() -> Void)?

    /// Inverts and tints whatever is under it while time is stopped.
    private let tint = UIView()
    private let invertLayer = CALayer()
    private let violetLayer = CALayer()

    private var link: CADisplayLink?
    private var startTime: CFTimeInterval = 0
    private var now: Double = 0
    private var played = Set<String>()
    private var finished = false
    private var kingImage: UIImage?
    private var ghostImage: UIImage?

    private struct Puff { var x, y, vx, vy, r0, r1: CGFloat; var born, life: Double }
    private var puffs: [Puff] = []
    private var jumpPuffs = false, impactPuffs = false

    private init(frame: CGRect, king: CGPoint, target: CGPoint, cell: CGFloat, kingPiece: Int, mate: Bool) {
        kingPt = king
        targetPt = target
        self.cell = cell
        self.kingPiece = kingPiece
        self.mate = mate
        if mate {
            tJump = 1.8; tWry = 2.7; tRoller = 3.9; tImpact = 4.9; tResume = 6.4; tEnd = 8.0
        } else {
            tJump = .infinity; tWry = .infinity; tRoller = .infinity; tImpact = .infinity; tResume = 2.2; tEnd = 2.9
        }
        super.init(frame: frame)
        backgroundColor = .clear
        isOpaque = false
        autoresizingMask = [.flexibleWidth, .flexibleHeight]
        tint.frame = frame
        tint.isUserInteractionEnabled = false
        tint.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        invertLayer.backgroundColor = UIColor.white.cgColor
        invertLayer.compositingFilter = "differenceBlendMode"
        violetLayer.backgroundColor = UIColor(red: 0.78, green: 0.55, blue: 1.0, alpha: 1).cgColor
        violetLayer.compositingFilter = "multiplyBlendMode"
        for l in [invertLayer, violetLayer] {
            l.frame = tint.bounds
            l.opacity = 0
            tint.layer.addSublayer(l)
        }
        kingImage = AvraChessStyle.image(kingPiece) ?? Self.glyphImage(kingPiece)
        if let k = kingImage { ghostImage = Self.golden(k) }
        let tap = UITapGestureRecognizer(target: self, action: #selector(skip))
        addGestureRecognizer(tap)
    }

    required init?(coder: NSCoder) { fatalError() }

    @objc private func skip() { finish() }

    private func start() {
        startTime = CACurrentMediaTime()
        hide?(true)
        once("stop", 0)
        let l = CADisplayLink(target: self, selector: #selector(frameTick))
        l.add(to: .main, forMode: .common)
        link = l
    }

    @objc private func frameTick() {
        now = CACurrentMediaTime() - startTime
        if now >= tEnd { finish(); return }
        once("jump", tJump)
        once("wry", tWry)
        once("roller", tRoller)
        if mate { once("resume", tResume) }
        let p = Self.ease(seg(tStop, 0.6)) * (1 - Self.ease(seg(tResume, mate ? 1.5 : 0.6)))
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        invertLayer.opacity = Float(p)
        violetLayer.opacity = Float(p)
        CATransaction.commit()
        setNeedsDisplay()
    }

    private func finish() {
        guard !finished else { return }
        finished = true
        link?.invalidate()
        link = nil
        tint.removeFromSuperview()
        removeFromSuperview()
        if Self.current === self { Self.current = nil }
        hide?(false)
        let e = onEnd
        onEnd = nil
        e?()
    }

    private func once(_ s: String, _ at: Double) {
        if now >= at && !played.contains(s) {
            played.insert(s)
            Self.sound(s)
        }
    }

    private func seg(_ a: Double, _ len: Double) -> CGFloat { Self.clamp(CGFloat((now - a) / len)) }
    private static func clamp(_ x: CGFloat) -> CGFloat { max(0, min(1, x)) }
    private static func ease(_ x: CGFloat) -> CGFloat { let x = clamp(x); return x * x * (3 - 2 * x) }
    private static func outBack(_ x: CGFloat) -> CGFloat { let x = clamp(x) - 1; return 1 + x * x * (2.7 * x + 1.7) }

    // MARK: drawing

    override func draw(_ rect: CGRect) {
        guard let c = UIGraphicsGetCurrentContext() else { return }
        let w = bounds.width, h = bounds.height
        let diag = hypot(w, h)

        // shake
        var shake: CGFloat = 0
        if now >= tWry && now < tRoller { shake = 0.012 * cell }
        if now >= tImpact && now < tImpact + 0.7 { shake = cell * 0.18 * (1 - CGFloat((now - tImpact) / 0.7)) }
        if now >= tStop && now < tStop + 0.25 { shake = max(shake, cell * 0.06) }
        let sx = shake > 0 ? CGFloat.random(in: -shake...shake) : 0, sy = shake > 0 ? CGFloat.random(in: -shake...shake) : 0
        tint.transform = CGAffineTransform(translationX: sx, y: sy)
        c.saveGState()
        c.translateBy(x: sx, y: sy)

        // wave fronts
        if now >= tStop && now < tStop + 0.9 {
            let p = CGFloat((now - tStop) / 0.9)
            let r = diag * Self.ease(p)
            c.setStrokeColor(UIColor(red: 1, green: 0.94, blue: 1, alpha: 0.86 * (1 - p)).cgColor)
            c.setLineWidth(cell * 0.5 * (1 - p) + 2)
            c.strokeEllipse(in: CGRect(x: kingPt.x - r, y: kingPt.y - r, width: 2 * r, height: 2 * r))
            let r2 = r * 0.93
            c.setStrokeColor(UIColor(red: 0.67, green: 0.35, blue: 1, alpha: 0.55 * (1 - p)).cgColor)
            c.setLineWidth(cell * 1.4 * (1 - p) + 2)
            c.strokeEllipse(in: CGRect(x: kingPt.x - r2, y: kingPt.y - r2, width: 2 * r2, height: 2 * r2))
        }
        if now >= tResume && now < tResume + 0.9 {
            let p = CGFloat((now - tResume) / 0.9)
            let r = diag * (1 - Self.ease(p))
            c.setStrokeColor(UIColor(white: 1, alpha: 0.63 * p).cgColor)
            c.setLineWidth(cell * 0.3 + 2)
            c.strokeEllipse(in: CGRect(x: kingPt.x - r, y: kingPt.y - r, width: 2 * r, height: 2 * r))
        }

        // where the king is
        let kx: CGFloat, ky: CGFloat, ks: CGFloat
        let hx = w / 2, hy = max(cell * 3, kingPt.y - cell * 4.5)
        if mate {
            let up = Self.ease(seg(tJump, 0.75)), back = Self.ease(seg(tResume, 0.7))
            let arc = sin(.pi * Self.clamp(CGFloat((now - tJump) / 0.75))) * cell * 1.2 * (1 - back)
            let pre: CGFloat = now < tJump ? Self.ease(seg(0, 0.9)) * 0.25 : 0
            let lx = kingPt.x + (hx - kingPt.x) * up, ly = kingPt.y + (hy - kingPt.y) * up - arc
            kx = lx + (kingPt.x - lx) * back
            ky = ly + (kingPt.y - ly) * back - pre * cell * 0.4 * (1 - up)
            let big = min(w, h) * 0.36
            ks = cell * (1 + pre) + (big - cell) * up * (1 - back)
        } else {
            let up = Self.ease(seg(0, 0.9)) * (1 - Self.ease(seg(tResume, 0.6)))
            kx = kingPt.x
            ky = kingPt.y - cell * 0.9 * up
            ks = cell * (1 + 0.7 * up)
        }
        if mate && now >= tJump && !jumpPuffs {
            jumpPuffs = true
            for _ in 0..<14 { puff(kingPt.x, kingPt.y, cell * 0.6, cell * CGFloat.random(in: 1...2), 0.9 + Double.random(in: 0...0.6)) }
        }

        // golden spirit
        let glow = mate ? Self.ease(seg(tJump + 0.4, 0.7)) * (1 - Self.ease(seg(tResume, 0.6)))
                        : Self.ease(seg(0, 0.8)) * (1 - Self.ease(seg(tResume, 0.5)))
        if glow > 0 {
            let gr = ks * (mate ? 1.7 : 1.3)
            let colors = [UIColor(red: 1, green: 0.84, blue: 0.35, alpha: 0.78 * glow).cgColor,
                          UIColor(red: 1, green: 0.67, blue: 0.12, alpha: 0.35 * glow).cgColor,
                          UIColor(red: 1, green: 0.6, blue: 0, alpha: 0).cgColor] as CFArray
            if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 0.55, 1]) {
                c.drawRadialGradient(g, startCenter: CGPoint(x: kx, y: ky), startRadius: 0, endCenter: CGPoint(x: kx, y: ky), endRadius: gr, options: [])
            }
            c.setLineCap(.round)
            c.setLineWidth(cell * 0.06)
            c.setStrokeColor(UIColor(red: 1, green: 0.88, blue: 0.47, alpha: 0.67 * glow).cgColor)
            for i in 0..<18 {
                let a = Double(i) * .pi * 2 / 18 + now / 0.9
                let r0 = gr * 0.75, r1 = gr * (1.05 + 0.25 * CGFloat(sin(now / 0.09 + Double(i))))
                c.move(to: CGPoint(x: kx + CGFloat(cos(a)) * r0, y: ky + CGFloat(sin(a)) * r0))
                c.addLine(to: CGPoint(x: kx + CGFloat(cos(a)) * r1, y: ky + CGFloat(sin(a)) * r1))
            }
            c.strokePath()
            if mate, let ghost = ghostImage {
                let gs = ks * 1.9 * (1 + 0.03 * CGFloat(sin(now / 0.12)))
                ghost.draw(in: CGRect(x: kx - gs / 2, y: ky - ks * 0.35 - gs / 2, width: gs, height: gs), blendMode: .normal, alpha: 0.6 * glow)
            }
        }

        // the king
        if let k = kingImage {
            c.saveGState()
            let wob: CGFloat = mate && now >= tWry && now < tRoller ? CGFloat(sin(now / 0.045)) * 4 * .pi / 180 : 0
            c.translateBy(x: kx, y: ky)
            c.rotate(by: wob)
            k.draw(in: CGRect(x: -ks / 2, y: -ks / 2, width: ks, height: ks))
            c.restoreGState()
        }

        // the road roller
        if mate && now >= tRoller {
            let fall = Self.clamp(CGFloat((now - tRoller) / (tImpact - tRoller)))
            let rw = cell * 4.2
            let landY = targetPt.y - rw * 0.18
            var ry = -rw + (landY + rw) * fall * fall
            var rx = targetPt.x + (1 - fall) * cell * 1.5
            var rot = (1 - fall) * -28 * .pi / 180
            if now >= tImpact {
                let b = CGFloat((now - tImpact) / 0.26)
                ry = landY - (b < 1 ? sin(.pi * b) * cell * 0.35 : 0)
                rx = targetPt.x
                rot = 0
            }
            let alpha = 1 - Self.ease(seg(tResume + 0.4, 0.9))
            drawRoller(c, x: rx, y: ry, w: rw, rot: rot, alpha: alpha)
            if !impactPuffs && now >= tImpact {
                impactPuffs = true
                for _ in 0..<26 { puff(targetPt.x, targetPt.y + cell * 0.6, cell * 2.2, cell * CGFloat.random(in: 1.2...2.7), 1.1 + Double.random(in: 0...0.9)) }
            }
        }

        drawPuffs(c)

        // words
        let m = min(w, h)
        if now >= tStop {
            let p = CGFloat((now - tStop) / 0.3)
            let out = mate ? 1 - Self.ease(seg(tWry - 0.3, 0.3)) : 1 - Self.ease(seg(tResume, 0.4))
            let sc = p < 1 ? 2.4 - 1.4 * Self.outBack(p) : 1
            shout(c, "ZA WARUDO!", x: w / 2, y: h * 0.16, size: m * 0.13, scale: sc, angle: -6, alpha: out * Self.clamp(p * 2))
        }
        if mate && now >= tWry {
            let p = Self.ease(seg(tWry, 0.35))
            let out = 1 - Self.ease(seg(tRoller + 0.4, 0.4))
            shout(c, "WRYYYYY!", x: -w * 0.6 + (w * 1.1) * p, y: h * 0.12, size: m * 0.15, scale: 1, angle: -10, alpha: out)
        }
        if mate && now >= tRoller {
            let p = Self.ease(seg(tRoller, 0.3))
            let out = 1 - Self.ease(seg(tImpact, 0.25))
            shout(c, "ROAD ROLLER!", x: w / 2, y: h * 0.1, size: m * 0.11, scale: 0.6 + 0.4 * p, angle: 5, alpha: out * p)
        }
        if mate && now >= tImpact {
            let p = CGFloat((now - tImpact) / 0.25)
            let out = 1 - Self.ease(seg(tResume, 0.5))
            let sc = p < 1 ? 2 - Self.outBack(p) : 1
            shout(c, "ズドドドン!", x: targetPt.x, y: targetPt.y - cell * 3.2, size: m * 0.14, scale: sc, angle: -12, alpha: out)
        }
        if mate && now >= tResume + 0.3 {
            let p = Self.ease(seg(tResume + 0.3, 0.4)) * (1 - Self.ease(seg(tEnd - 0.5, 0.4)))
            let shadow = NSShadow()
            shadow.shadowColor = UIColor(white: 0, alpha: 0.8 * p)
            shadow.shadowBlurRadius = 6
            shadow.shadowOffset = CGSize(width: 0, height: 2)
            let style = NSMutableParagraphStyle()
            style.alignment = .center
            let s = NSAttributedString(string: "…и время снова пошло", attributes: [
                .font: UIFont.systemFont(ofSize: m * 0.055, weight: .bold),
                .foregroundColor: UIColor(white: 1, alpha: p), .shadow: shadow, .paragraphStyle: style])
            s.draw(in: CGRect(x: 0, y: h * 0.86, width: w, height: m * 0.1))
        }
        c.restoreGState()
    }

    private func puff(_ x: CGFloat, _ y: CGFloat, _ spread: CGFloat, _ size: CGFloat, _ life: Double) {
        let a = CGFloat.random(in: 0...(2 * .pi))
        let v = spread * CGFloat.random(in: 0.6...1.6)
        puffs.append(Puff(x: x + CGFloat.random(in: -1...1) * spread * 0.4, y: y + CGFloat.random(in: -1...1) * spread * 0.15,
                          vx: cos(a) * v, vy: -abs(sin(a)) * v * 0.6, r0: size * 0.35, r1: size, born: now, life: life))
    }

    private func drawPuffs(_ c: CGContext) {
        puffs.removeAll { now - $0.born >= $0.life }
        for p in puffs {
            let t = CGFloat((now - p.born) / p.life)
            let e = 1 - (1 - t) * (1 - t)
            let r = p.r0 + (p.r1 - p.r0) * e
            let x = p.x + p.vx * e, y = p.y + p.vy * e
            c.setFillColor(UIColor(red: 0.47, green: 0.37, blue: 0.47, alpha: 0.59 * (1 - t)).cgColor)
            c.fillEllipse(in: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r))
            let r2 = r * 0.6
            c.setFillColor(UIColor(red: 0.75, green: 0.65, blue: 0.73, alpha: 0.35 * (1 - t)).cgColor)
            c.fillEllipse(in: CGRect(x: x - r * 0.25 - r2, y: y - r * 0.25 - r2, width: 2 * r2, height: 2 * r2))
        }
    }

    private func shout(_ c: CGContext, _ s: String, x: CGFloat, y: CGFloat, size: CGFloat, scale: CGFloat, angle: CGFloat, alpha: CGFloat) {
        guard alpha > 0 else { return }
        var size = size
        var font = UIFont.systemFont(ofSize: size, weight: .black)
        if let d = font.fontDescriptor.withSymbolicTraits([.traitBold, .traitItalic]) { font = UIFont(descriptor: d, size: size) }
        var tw = (s as NSString).size(withAttributes: [.font: font]).width
        let maxW = bounds.width * 0.92 / max(0.01, scale)
        if tw > maxW {
            size *= maxW / tw
            font = font.withSize(size)
            tw = maxW
        }
        c.saveGState()
        c.translateBy(x: x, y: y)
        c.rotate(by: angle * .pi / 180)
        c.scaleBy(x: scale, y: scale)
        c.concatenate(CGAffineTransform(a: 1, b: 0, c: -0.18, d: 1, tx: 0, ty: 0))
        c.setAlpha(Self.clamp(alpha))
        let origin = CGPoint(x: -tw / 2, y: -size * 0.6)
        // outline
        (s as NSString).draw(at: origin, withAttributes: [.font: font, .strokeColor: UIColor(red: 0.16, green: 0.04, blue: 0.16, alpha: 1),
                                                           .strokeWidth: 16, .foregroundColor: UIColor.clear])
        // golden fill: text as a mask over a gradient
        c.saveGState()
        c.beginTransparencyLayer(auxiliaryInfo: nil)
        (s as NSString).draw(at: origin, withAttributes: [.font: font, .foregroundColor: UIColor.white])
        c.setBlendMode(.sourceIn)
        let colors = [UIColor(red: 1, green: 0.96, blue: 0.69, alpha: 1).cgColor, UIColor(red: 1, green: 0.76, blue: 0.1, alpha: 1).cgColor,
                      UIColor(red: 0.88, green: 0.41, blue: 0.04, alpha: 1).cgColor] as CFArray
        if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 0.5, 1]) {
            c.drawLinearGradient(g, start: CGPoint(x: 0, y: -size * 0.6), end: CGPoint(x: 0, y: size * 0.6), options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        }
        c.endTransparencyLayer()
        c.restoreGState()
        c.restoreGState()
    }

    /// A side-view road roller `w` wide, its drum bottom at (x, y + w * 0.18).
    private func drawRoller(_ c: CGContext, x: CGFloat, y: CGFloat, w: CGFloat, rot: CGFloat, alpha: CGFloat) {
        guard alpha > 0 else { return }
        c.saveGState()
        c.setAlpha(alpha)
        c.beginTransparencyLayer(auxiliaryInfo: nil)
        c.translateBy(x: x, y: y)
        c.rotate(by: rot)
        c.translateBy(x: -x, y: -y)
        let u = w / 100, left = x - 50 * u, ground = y + 18 * u
        func rr(_ r: CGRect, _ rad: CGFloat, _ col: UIColor) {
            col.setFill()
            UIBezierPath(roundedRect: r, cornerRadius: rad).fill()
        }
        func circle(_ cx: CGFloat, _ cy: CGFloat, _ r: CGFloat, _ col: UIColor) {
            c.setFillColor(col.cgColor)
            c.fillEllipse(in: CGRect(x: cx - r, y: cy - r, width: 2 * r, height: 2 * r))
        }
        let yellow = UIColor(red: 0.95, green: 0.72, blue: 0.02, alpha: 1), dark = UIColor(red: 0.16, green: 0.16, blue: 0.19, alpha: 1)
        c.setFillColor(UIColor(white: 0, alpha: 0.33).cgColor)
        c.fillEllipse(in: CGRect(x: left - 4 * u, y: ground - 3 * u, width: 108 * u, height: 7 * u))
        circle(left + 80 * u, ground - 14 * u, 14 * u, dark)
        circle(left + 80 * u, ground - 14 * u, 6 * u, UIColor(red: 0.54, green: 0.56, blue: 0.6, alpha: 1))
        rr(CGRect(x: left + 18 * u, y: ground - 42 * u, width: 82 * u, height: 26 * u), 4 * u, yellow)
        rr(CGRect(x: left + 64 * u, y: ground - 52 * u, width: 34 * u, height: 12 * u), 3 * u, yellow)
        rr(CGRect(x: left + 40 * u, y: ground - 82 * u, width: 26 * u, height: 40 * u), 3 * u, dark)
        rr(CGRect(x: left + 36 * u, y: ground - 86 * u, width: 34 * u, height: 6 * u), 2 * u, yellow)
        rr(CGRect(x: left + 44 * u, y: ground - 76 * u, width: 18 * u, height: 18 * u), 2 * u, UIColor(red: 0.62, green: 0.83, blue: 0.94, alpha: 1))
        c.saveGState()
        c.clip(to: CGRect(x: left + 18 * u, y: ground - 42 * u, width: 14 * u, height: 26 * u))
        c.setFillColor(dark.cgColor)
        for i in -3..<6 {
            let sx = left + 18 * u + CGFloat(i) * 6 * u
            c.move(to: CGPoint(x: sx, y: ground - 16 * u))
            c.addLine(to: CGPoint(x: sx + 3 * u, y: ground - 16 * u))
            c.addLine(to: CGPoint(x: sx + 29 * u, y: ground - 42 * u))
            c.addLine(to: CGPoint(x: sx + 26 * u, y: ground - 42 * u))
            c.closePath()
        }
        c.fillPath()
        c.restoreGState()
        let dcx = left + 18 * u, dcy = ground - 20 * u
        c.saveGState()
        c.addEllipse(in: CGRect(x: dcx - 20 * u, y: dcy - 20 * u, width: 40 * u, height: 40 * u))
        c.clip()
        let drum = [UIColor(red: 0.84, green: 0.85, blue: 0.88, alpha: 1).cgColor, UIColor(red: 0.48, green: 0.51, blue: 0.56, alpha: 1).cgColor,
                    UIColor(red: 0.24, green: 0.26, blue: 0.29, alpha: 1).cgColor] as CFArray
        if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: drum, locations: [0, 0.5, 1]) {
            c.drawLinearGradient(g, start: CGPoint(x: 0, y: dcy - 20 * u), end: CGPoint(x: 0, y: dcy + 20 * u), options: [])
        }
        c.restoreGState()
        circle(dcx, dcy, 7 * u, dark)
        circle(dcx, dcy, 4 * u, yellow)
        c.setFillColor(dark.cgColor)
        c.fill(CGRect(x: left + 90 * u, y: ground - 66 * u, width: 3 * u, height: 14 * u))
        c.endTransparencyLayer()
        c.restoreGState()
    }

    // MARK: images

    private static func glyphImage(_ piece: Int) -> UIImage {
        let size = CGSize(width: 128, height: 128)
        return UIGraphicsImageRenderer(size: size).image { _ in
            let s = NSAttributedString(string: piece > 0 ? "♔\u{FE0E}" : "♚\u{FE0E}", attributes: [
                .font: UIFont.systemFont(ofSize: 104), .foregroundColor: piece > 0 ? UIColor.white : UIColor.black,
                .strokeColor: piece > 0 ? UIColor.black : UIColor.white, .strokeWidth: -3])
            let r = s.size()
            s.draw(at: CGPoint(x: (size.width - r.width) / 2, y: (size.height - r.height) / 2))
        }
    }

    /// The same picture filled with gold, keeping its outline.
    private static func golden(_ img: UIImage) -> UIImage {
        UIGraphicsImageRenderer(size: img.size).image { ctx in
            let r = CGRect(origin: .zero, size: img.size)
            img.draw(in: r)
            ctx.cgContext.setBlendMode(.sourceAtop)
            UIColor(red: 1, green: 0.76, blue: 0.23, alpha: 1).setFill()
            ctx.cgContext.fill(r)
        }
    }
}
