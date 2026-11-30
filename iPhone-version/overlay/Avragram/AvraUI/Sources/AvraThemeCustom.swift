import Foundation
import SwiftUI

/// Per-theme customization (the ⚙︎ of a theme): a font for each part of the interface, bubble corners,
/// animations. Stored per theme; the active theme's values are written to the keys the app reads:
/// avra.font.family / .titles / .messages / .chatlist / .time (fonts, read at launch) and
/// avra.anim.appear / .background / .open / .send (animations, read live).
enum AvraThemeCustom {
    enum Part: String, CaseIterable, Identifiable {
        case titles, messages, chatList, ui, time
        var id: String { rawValue }
        var title: String {
            switch self {
            case .titles: return L("Заголовки", "Titles")
            case .messages: return L("Сообщения", "Messages")
            case .chatList: return L("Список чатов", "Chat list")
            case .ui: return L("Меню", "Menus")
            case .time: return L("Время", "Time")
            }
        }
        /// the key the app's font code reads
        var appKey: String {
            switch self {
            case .titles: return "avra.font.titles"
            case .messages: return "avra.font.messages"
            case .chatList: return "avra.font.chatlist"
            case .ui: return "avra.font.family"
            case .time: return "avra.font.time"
            }
        }
    }

    /// "system" = San Francisco; anything else is a bundled family name.
    static let system = "system"

    private static func key(_ style: String, _ field: String) -> String { "avra.theme.\(style).\(field)" }

    /// Themes that come with several fonts out of the box (the rest use their one font everywhere).
    private static let curated: [String: [Part: String]] = [
        "avra_gothic": [.titles: "Playfair Display", .messages: "Lora", .chatList: "Kurale", .ui: "Kurale", .time: "Kurale"],
        "avra_royal": [.titles: "Playfair Display", .messages: "Lora", .chatList: "Playfair Display", .ui: "Raleway", .time: "Raleway"],
        "avra_miami": [.titles: "Russo One", .messages: "Exo 2", .chatList: "Russo One", .ui: "Exo 2", .time: "Exo 2"],
        "avra_cyber": [.titles: "Unbounded", .messages: "Exo 2", .chatList: "Oswald", .ui: "Oswald", .time: "JetBrains Mono"],
        "avra_neon_sunset": [.titles: "Unbounded", .messages: "Exo 2", .chatList: "Exo 2", .ui: "Exo 2", .time: "Exo 2"],
        "avra_pixel": [.titles: "Press Start 2P", .messages: "JetBrains Mono", .chatList: "Press Start 2P", .ui: "Rubik", .time: "Press Start 2P"],
        "avra_notebook": [.titles: "Caveat", .messages: "Caveat", .chatList: "Caveat", .ui: "Comfortaa", .time: "Comfortaa"],
        "avra_sakura": [.titles: "Comfortaa", .messages: "Nunito", .chatList: "Comfortaa", .ui: "Nunito", .time: "Nunito"],
        "avra_anime": [.titles: "Comfortaa", .messages: "Nunito", .chatList: "Comfortaa", .ui: "Nunito", .time: "Nunito"],
        "avra_coffee": [.titles: "Lora", .messages: "Golos Text", .chatList: "Lora", .ui: "Golos Text", .time: "Golos Text"],
    ]

    static func defaultFont(_ part: Part, _ style: AvraStyle) -> String {
        curated[style.id]?[part] ?? style.font
    }

    static func font(_ part: Part, _ style: AvraStyle) -> String {
        UserDefaults.standard.string(forKey: key(style.id, "font." + part.rawValue)) ?? defaultFont(part, style)
    }

    static func setFont(_ part: Part, _ style: AvraStyle, _ family: String?) {
        let k = key(style.id, "font." + part.rawValue)
        if let family = family { UserDefaults.standard.set(family, forKey: k) } else { UserDefaults.standard.removeObject(forKey: k) }
    }

    static func radius(_ style: AvraStyle) -> Int32 {
        (UserDefaults.standard.object(forKey: key(style.id, "radius")) as? Int).map { Int32($0) } ?? style.bubbleRadius
    }

    static func setRadius(_ style: AvraStyle, _ r: Int32) {
        UserDefaults.standard.set(Int(r), forKey: key(style.id, "radius"))
    }

    // MARK: animations

    enum Anim: String, CaseIterable, Identifiable {
        case appear, background, open, send
        var id: String { rawValue }
        var title: String {
            switch self {
            case .appear: return L("Появление сообщений", "Message appearance")
            case .background: return L("Живой фон чата", "Live chat background")
            case .open: return L("Открытие чата", "Opening a chat")
            case .send: return L("Кнопка отправки", "Send button")
            }
        }
        /// value id, title
        var options: [(String, String)] {
            switch self {
            case .appear: return [("default", L("Как в Telegram", "Telegram default")), ("fade", L("Дымка", "Mist")), ("spring", L("Пружинка", "Spring")), ("neon", L("Неоновая вспышка", "Neon flash")), ("drop", L("Падение сверху", "Drop in"))]
            case .background: return [("none", L("Нет", "None")), ("candles", L("Свечи мерцают", "Flickering candles")), ("petals", L("Лепестки", "Petals")), ("neon", L("Неоновые искры", "Neon sparks")), ("snow", L("Снег", "Snow")), ("stars", L("Звёзды", "Stars")), ("matrix", L("Цифровой дождь", "Digital rain")), ("bubbles", L("Пузырьки", "Bubbles"))]
            case .open: return [("default", L("Как в Telegram", "Telegram default")), ("fade", L("Проявление", "Fade in")), ("zoom", L("Приближение", "Zoom")), ("flash", L("Вспышка цвета темы", "Theme color flash"))]
            case .send: return [("default", L("Как в Telegram", "Telegram default")), ("pulse", L("Пульс", "Pulse")), ("rocket", L("Ракета", "Rocket")), ("spin", L("Вращение", "Spin"))]
            }
        }
        var appKey: String { "avra.anim." + rawValue }
    }

    private static let curatedAnims: [String: [Anim: String]] = [
        "avra_gothic": [.appear: "fade", .background: "candles", .open: "fade"],
        "avra_royal": [.appear: "fade", .background: "candles"],
        "avra_sakura": [.appear: "spring", .background: "petals"],
        "avra_anime": [.appear: "spring", .background: "petals", .send: "pulse"],
        "avra_miami": [.appear: "neon", .background: "neon", .open: "flash", .send: "pulse"],
        "avra_neon_sunset": [.appear: "neon", .background: "neon"],
        "avra_cyber": [.appear: "neon", .background: "neon", .open: "flash", .send: "rocket"],
        "avra_neon": [.appear: "neon", .background: "neon"],
        "avra_matrix": [.appear: "drop", .background: "matrix"],
        "avra_terminal": [.background: "matrix"],
        "avra_ice": [.background: "snow"],
        "avra_midnight": [.background: "stars"],
        "avra_aurora": [.background: "stars"],
        "avra_ocean": [.background: "bubbles", .appear: "spring"],
        "avra_pixel": [.send: "spin"],
    ]

    static func defaultAnim(_ a: Anim, _ style: AvraStyle) -> String {
        curatedAnims[style.id]?[a] ?? (a == .background ? "none" : "default")
    }

    static func anim(_ a: Anim, _ style: AvraStyle) -> String {
        UserDefaults.standard.string(forKey: key(style.id, "anim." + a.rawValue)) ?? defaultAnim(a, style)
    }

    static func setAnim(_ a: Anim, _ style: AvraStyle, _ value: String) {
        UserDefaults.standard.set(value, forKey: key(style.id, "anim." + a.rawValue))
        if UserDefaults.standard.string(forKey: AvraAppearance.styleKey) == style.id {
            UserDefaults.standard.set(value, forKey: a.appKey)
            if a == .background { NotificationCenter.default.post(name: AvraWallpaper.changed, object: nil) }
        }
    }

    /// The active theme's fonts and animations, written for the app. True when a font changed
    /// (fonts take effect after a restart).
    @discardableResult
    static func writeEffective(_ style: AvraStyle) -> Bool {
        var fontChanged = false
        for part in Part.allCases {
            let value = font(part, style)
            let stored: String? = part == .ui ? (value == system ? nil : value) : value
            if UserDefaults.standard.string(forKey: part.appKey) != stored {
                fontChanged = true
                if let stored = stored { UserDefaults.standard.set(stored, forKey: part.appKey) } else { UserDefaults.standard.removeObject(forKey: part.appKey) }
            }
        }
        for a in Anim.allCases {
            UserDefaults.standard.set(anim(a, style), forKey: a.appKey)
        }
        AvraWallpaper.writeEffective(style)
        return fontChanged
    }

    static func reset(_ style: AvraStyle) {
        for part in Part.allCases { setFont(part, style, nil) }
        UserDefaults.standard.removeObject(forKey: key(style.id, "radius"))
        for a in Anim.allCases { UserDefaults.standard.removeObject(forKey: key(style.id, "anim." + a.rawValue)) }
    }
}
