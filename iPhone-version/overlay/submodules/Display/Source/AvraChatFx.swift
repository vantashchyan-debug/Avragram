import Foundation
import UIKit
import QuartzCore

/// Avragram theme animations in the chat. The active theme writes its choices to UserDefaults
/// ("avra.anim.appear" / "open" / "send" / "background"); they are read when an animation starts.
public enum AvraChatFx {
    public static func setting(_ name: String) -> String {
        return UserDefaults.standard.string(forKey: "avra.anim." + name) ?? "default"
    }

    /// A transform that scales by `scale` around `point` (in the layer's own coordinates, origin at its center).
    private static func scale(_ scale: CGFloat, around point: CGPoint) -> CATransform3D {
        var t = CATransform3DMakeTranslation(point.x, point.y, 0.0)
        t = CATransform3DScale(t, scale, scale, 1.0)
        return CATransform3DTranslate(t, -point.x, -point.y, 0.0)
    }

    /// A new message appeared. `focus`: the bubble's center in the layer's bounds (nil = the layer's center).
    public static func messageAppeared(layer: CALayer, focus: CGPoint?, accent: UIColor) {
        let kind = setting("appear")
        switch kind {
        case "fade":
            let a = CABasicAnimation(keyPath: "opacity")
            a.fromValue = 0.0
            a.toValue = 1.0
            a.duration = 0.55
            a.timingFunction = CAMediaTimingFunction(name: .easeOut)
            layer.add(a, forKey: "avraAppear")
        case "spring":
            let center = CGPoint(x: layer.bounds.midX, y: layer.bounds.midY)
            let f = focus ?? center
            let a = CASpringAnimation(keyPath: "transform")
            a.fromValue = NSValue(caTransform3D: AvraChatFx.scale(0.4, around: CGPoint(x: f.x - center.x, y: f.y - center.y)))
            a.toValue = NSValue(caTransform3D: CATransform3DIdentity)
            a.damping = 11.0
            a.stiffness = 220.0
            a.mass = 1.0
            a.duration = a.settlingDuration
            layer.add(a, forKey: "avraAppear")
            let o = CABasicAnimation(keyPath: "opacity")
            o.fromValue = 0.0
            o.toValue = 1.0
            o.duration = 0.18
            layer.add(o, forKey: "avraAppearAlpha")
        case "neon":
            layer.shadowColor = accent.cgColor
            layer.shadowOffset = CGSize()
            layer.shadowRadius = 14.0
            layer.shadowOpacity = 0.0
            let a = CABasicAnimation(keyPath: "shadowOpacity")
            a.fromValue = 0.95
            a.toValue = 0.0
            a.duration = 0.8
            a.timingFunction = CAMediaTimingFunction(name: .easeOut)
            layer.add(a, forKey: "avraAppear")
        case "drop":
            let a = CASpringAnimation(keyPath: "position.y")
            a.fromValue = -60.0
            a.toValue = 0.0
            a.isAdditive = true
            a.damping = 12.0
            a.stiffness = 260.0
            a.duration = a.settlingDuration
            layer.add(a, forKey: "avraAppear")
        default:
            break
        }
    }

    /// A chat was opened: the message list fades / zooms in, or the theme color flashes over it.
    public static func chatOpened(listLayer: CALayer, accent: UIColor) {
        switch setting("open") {
        case "fade":
            let a = CABasicAnimation(keyPath: "opacity")
            a.fromValue = 0.0
            a.toValue = 1.0
            a.duration = 0.4
            a.timingFunction = CAMediaTimingFunction(name: .easeOut)
            listLayer.add(a, forKey: "avraOpen")
        case "zoom":
            let a = CASpringAnimation(keyPath: "transform.scale")
            a.fromValue = 0.92
            a.toValue = 1.0
            a.damping = 16.0
            a.stiffness = 240.0
            a.duration = a.settlingDuration
            listLayer.add(a, forKey: "avraOpen")
            let o = CABasicAnimation(keyPath: "opacity")
            o.fromValue = 0.0
            o.toValue = 1.0
            o.duration = 0.25
            listLayer.add(o, forKey: "avraOpenAlpha")
        case "flash":
            let flash = CALayer()
            flash.frame = listLayer.bounds
            flash.backgroundColor = accent.cgColor
            flash.opacity = 0.0
            listLayer.addSublayer(flash)
            CATransaction.begin()
            CATransaction.setCompletionBlock {
                flash.removeFromSuperlayer()
            }
            let a = CABasicAnimation(keyPath: "opacity")
            a.fromValue = 0.35
            a.toValue = 0.0
            a.duration = 0.55
            a.timingFunction = CAMediaTimingFunction(name: .easeOut)
            flash.add(a, forKey: "avraFlash")
            CATransaction.commit()
        default:
            break
        }
    }

    /// The send button was pressed.
    public static func sendPressed(buttonLayer: CALayer) {
        switch setting("send") {
        case "pulse":
            let a = CAKeyframeAnimation(keyPath: "transform.scale")
            a.values = [1.0, 1.3, 0.92, 1.0]
            a.keyTimes = [0.0, 0.35, 0.7, 1.0]
            a.duration = 0.35
            buttonLayer.add(a, forKey: "avraSend")
        case "rocket":
            let a = CAKeyframeAnimation(keyPath: "position.y")
            a.values = [0.0, -36.0, -36.0, 0.0]
            a.keyTimes = [0.0, 0.35, 0.5, 1.0]
            a.isAdditive = true
            a.duration = 0.5
            let o = CAKeyframeAnimation(keyPath: "opacity")
            o.values = [1.0, 0.0, 0.0, 1.0]
            o.keyTimes = [0.0, 0.35, 0.5, 1.0]
            o.duration = 0.5
            buttonLayer.add(a, forKey: "avraSend")
            buttonLayer.add(o, forKey: "avraSendAlpha")
        case "spin":
            let a = CABasicAnimation(keyPath: "transform.rotation.z")
            a.fromValue = 0.0
            a.toValue = Double.pi * 2.0
            a.duration = 0.45
            a.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            buttonLayer.add(a, forKey: "avraSend")
        default:
            break
        }
    }
}

/// The live background's particle motion (chat background and the theme preview use the same math).
/// Positions are a function of time only.
public enum AvraParticleMath {
    public enum Shape {
        case circle
        case petal
        case glyph(String)
    }

    public struct Particle {
        public var rect: CGRect
        public var color: UIColor
        public var shape: Shape
    }

    private static func rnd(_ i: Int, _ salt: Int) -> Double {
        var x = UInt64(truncatingIfNeeded: i &* 2654435761 &+ salt &* 40503)
        x ^= x >> 13
        x = x &* 0x5bd1e995
        x ^= x >> 15
        return Double(x % 10_000) / 10_000.0
    }

    /// Two layers per candle (halo + flame), one per other particle.
    public static func layerCount(_ kind: String) -> Int {
        return kind == "candles" ? count(kind) * 2 : count(kind)
    }

    public static func count(_ kind: String) -> Int {
        switch kind {
        case "candles": return 14
        case "petals": return 18
        case "neon": return 22
        case "snow": return 40
        case "stars": return 45
        case "matrix": return 26
        case "bubbles": return 16
        default: return 0
        }
    }

    private static let glyphs = ["0", "1", "ア", "カ", "サ", "7", "ﾊ", "Z"]

    public static func particles(kind: String, t: Double, size: CGSize, accent: UIColor, dark: Bool) -> [Particle] {
        let w = Double(size.width), h = Double(size.height)
        var out: [Particle] = []
        out.reserveCapacity(layerCount(kind))
        for i in 0 ..< count(kind) {
            let a = rnd(i, 1), b = rnd(i, 2), c = rnd(i, 3)
            switch kind {
            case "candles":
                let x = a * w, y = h * (0.15 + 0.8 * b)
                let flicker = 0.55 + 0.45 * sin(t * (5.0 + 6.0 * c) + a * 20.0) * sin(t * 2.3 + b * 9.0)
                let r = 3.0 + 4.0 * c
                out.append(Particle(rect: CGRect(x: x - r * 2.0, y: y - r * 2.0, width: r * 4.0, height: r * 4.0), color: UIColor.orange.withAlphaComponent(CGFloat(0.12 * flicker)), shape: .circle))
                out.append(Particle(rect: CGRect(x: x - r / 2.0, y: y - r / 2.0, width: r, height: r), color: UIColor(red: 1.0, green: 0.85, blue: 0.5, alpha: CGFloat(0.5 + 0.4 * flicker)), shape: .circle))
            case "petals":
                let speed = 18.0 + 22.0 * b
                let y = (b * h + t * speed).truncatingRemainder(dividingBy: h + 20.0) - 10.0
                let x = a * w + sin(t * (0.6 + c) + a * 10.0) * 18.0
                out.append(Particle(rect: CGRect(x: x, y: y, width: 7.0 + 4.0 * c, height: 4.0 + 2.0 * c), color: UIColor(red: 1.0, green: 0.72, blue: 0.82, alpha: 0.85), shape: .petal))
            case "neon":
                let y = h - (b * h + t * (25.0 + 35.0 * c)).truncatingRemainder(dividingBy: h + 10.0)
                let x = a * w + sin(t * 2.0 + b * 8.0) * 6.0
                let r = 1.5 + 2.0 * c
                let color = i % 2 == 0 ? accent : UIColor(red: 1.0, green: 0.3, blue: 0.8, alpha: 1.0)
                out.append(Particle(rect: CGRect(x: x - r, y: y - r, width: r * 2.0, height: r * 2.0), color: color.withAlphaComponent(0.9), shape: .circle))
            case "snow":
                let y = (b * h + t * (12.0 + 20.0 * c)).truncatingRemainder(dividingBy: h + 10.0) - 5.0
                let x = a * w + sin(t + a * 12.0) * 10.0
                let r = 1.0 + 2.2 * c
                out.append(Particle(rect: CGRect(x: x - r, y: y - r, width: r * 2.0, height: r * 2.0), color: UIColor.white.withAlphaComponent(0.85), shape: .circle))
            case "stars":
                let tw = 0.3 + 0.7 * abs(sin(t * (0.8 + 2.0 * c) + a * 30.0))
                let r = 0.8 + 1.6 * c
                out.append(Particle(rect: CGRect(x: a * w - r, y: b * h - r, width: r * 2.0, height: r * 2.0), color: UIColor.white.withAlphaComponent(CGFloat(tw)), shape: .circle))
            case "matrix":
                let col = (a * w / 14.0).rounded(.down) * 14.0
                let y = (b * h + t * (40.0 + 60.0 * c)).truncatingRemainder(dividingBy: h + 40.0) - 20.0
                let glyph = glyphs[Int(t * 6.0 + Double(i)) % glyphs.count]
                out.append(Particle(rect: CGRect(x: col, y: y, width: 12.0, height: 12.0), color: UIColor(red: 0.2, green: 1.0, blue: 0.4, alpha: 0.75), shape: .glyph(glyph)))
            case "bubbles":
                let y = h - (b * h + t * (15.0 + 25.0 * c)).truncatingRemainder(dividingBy: h + 20.0)
                let x = a * w + sin(t * 1.5 + b * 7.0) * 8.0
                let r = 3.0 + 6.0 * c
                out.append(Particle(rect: CGRect(x: x - r, y: y - r, width: r * 2.0, height: r * 2.0), color: UIColor.white.withAlphaComponent(dark ? 0.18 : 0.35), shape: .circle))
            default:
                break
            }
        }
        return out
    }
}
