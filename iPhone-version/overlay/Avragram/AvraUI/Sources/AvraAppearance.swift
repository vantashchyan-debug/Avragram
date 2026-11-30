import Foundation
import UIKit
import SwiftUI
import SGSwiftUI
import SwiftSignalKit
import TelegramCore
import TelegramUIPreferences
import AccountContext

/// Avragram → Appearance: the 35 Avragram themes (palette + wallpaper + bubbles + font), the 20 fonts
/// and bubble roundness. Colors go through Telegram's own accent color / wallpaper settings, so they
/// survive restarts and sync like a normal Telegram theme; the font needs a restart.
enum AvraAppearance {
    static let fontKey = "avra.font.family"
    static let styleKey = "avra.style.id"

    static var currentFont: String? {
        get { UserDefaults.standard.string(forKey: fontKey) }
        set {
            if let v = newValue, !v.isEmpty { UserDefaults.standard.set(v, forKey: fontKey) } else { UserDefaults.standard.removeObject(forKey: fontKey) }
        }
    }

    static func apply(_ style: AvraStyle, context: AccountContext, font: Bool) {
        UserDefaults.standard.set(style.id, forKey: styleKey)
        AvraMessageSounds.refresh()
        if font { AvraThemeCustom.writeEffective(style) }
        let index = Int32(1000 + (AvraStyle.all.firstIndex { $0.id == style.id } ?? 0))
        let wallpaper = TelegramWallpaper.gradient(TelegramWallpaper.Gradient(id: nil, colors: style.wallpaper, settings: WallpaperSettings()))
        let accent = PresentationThemeAccentColor(index: index, baseColor: .custom, accentColor: style.accent, bubbleColors: [style.outBubble], wallpaper: wallpaper)
        let reference = PresentationThemeReference.builtin(style.dark ? .night : .day)
        let _ = updatePresentationThemeSettingsInteractively(accountManager: context.sharedContext.accountManager, { current in
            var updated = current
            updated.theme = reference
            updated.automaticThemeSwitchSetting.force = false
            updated.automaticThemeSwitchSetting.trigger = .explicitNone
            var accents = updated.themeSpecificAccentColors
            accents[reference.index] = accent
            updated.themeSpecificAccentColors = accents
            var wallpapers = updated.themeSpecificChatWallpapers
            wallpapers[coloredThemeIndex(reference: reference, accentColor: accent)] = wallpaper
            updated.themeSpecificChatWallpapers = wallpapers
            let r = max(0, min(17, AvraThemeCustom.radius(style)))
            updated.chatBubbleSettings = PresentationChatBubbleSettings(mainRadius: r, auxiliaryRadius: max(2, r / 2), mergeBubbleCorners: true)
            return updated
        }).start()
    }

    static func setBubbleRadius(_ r: Int32, context: AccountContext) {
        let _ = updatePresentationThemeSettingsInteractively(accountManager: context.sharedContext.accountManager, { current in
            var updated = current
            updated.chatBubbleSettings = PresentationChatBubbleSettings(mainRadius: r, auxiliaryRadius: max(2, r / 2), mergeBubbleCorners: true)
            return updated
        }).start()
    }

    static func color(_ v: UInt32) -> Color {
        Color(red: Double((v >> 16) & 0xFF) / 255, green: Double((v >> 8) & 0xFF) / 255, blue: Double(v & 0xFF) / 255)
    }
}

struct AvraAppearanceScreen: View {
    let context: AccountContext
    @Environment(\.sgTheme) var theme
    @State var selected: String? = UserDefaults.standard.string(forKey: AvraAppearance.styleKey)
    @State var restartNeeded = false
    @Environment(\.sgNavigation) var navigation

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if restartNeeded {
                    Text(L("Шрифт сменится после перезапуска Avragram: смахни приложение из списка открытых и открой снова.", "The font changes after Avragram restarts: swipe the app away in the app switcher and open it again."))
                        .font(.footnote).padding(12).frame(maxWidth: .infinity, alignment: .leading)
                        .background(RoundedRectangle(cornerRadius: 12).fill(theme.accentColor.opacity(0.15)))
                }
                Text(L("ГОТОВЫЕ ТЕМЫ", "THEMES")).font(.caption.bold()).foregroundColor(theme.secondaryTextColor)
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    ForEach(AvraStyle.all) { s in
                        Button(action: {
                            selected = s.id
                            let keys = AvraThemeCustom.Part.allCases.map { $0.appKey }
                            let before = keys.map { UserDefaults.standard.string(forKey: $0) }
                            AvraAppearance.apply(s, context: context, font: true)
                            if before != keys.map({ UserDefaults.standard.string(forKey: $0) }) { restartNeeded = true }
                            AvraHaptics.tap()
                        }) { card(s) }.buttonStyle(.plain)
                    }
                }
                Text(L("Тап по карточке включает тему. ⚙︎ — её шрифты по частям, скругление, анимации, обои и звуки.", "Tap a card to turn the theme on. ⚙︎ sets its fonts per part, corners, animations, wallpaper and sounds."))
                    .font(.footnote).foregroundColor(theme.secondaryTextColor)
            }
            .padding(16)
        }
        .background(theme.backgroundColor.ignoresSafeArea())
        .sgNavigationTitle(L("Оформление", "Appearance"))
    }

    private func card(_ s: AvraStyle) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            ZStack(alignment: .bottomTrailing) {
                LinearGradient(colors: s.wallpaper.map { AvraAppearance.color($0) }, startPoint: .topLeading, endPoint: .bottomTrailing)
                    .frame(height: 70)
                RoundedRectangle(cornerRadius: CGFloat(s.bubbleRadius))
                    .fill(AvraAppearance.color(s.outBubble))
                    .frame(width: 70, height: 24)
                    .padding(8)
            }
            .cornerRadius(10)
            HStack(spacing: 4) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(s.title).font(.custom(AvraThemeCustom.font(.titles, s) == AvraThemeCustom.system ? "System" : AvraThemeCustom.font(.titles, s), size: 15).weight(.semibold)).foregroundColor(theme.primaryTextColor).lineLimit(1)
                    Text(fontSummary(s)).font(.caption).foregroundColor(theme.secondaryTextColor).lineLimit(1)
                }
                Spacer(minLength: 0)
                Button(action: {
                    navigation?.push(title: s.title) { AvraThemeEditorScreen(context: context, style: s) }
                }) {
                    Image(systemName: "gearshape.fill").font(.system(size: 15))
                        .foregroundColor(selected == s.id ? .white : theme.primaryTextColor)
                        .frame(width: 34, height: 34)
                        .background(Circle().fill(selected == s.id ? theme.accentColor : theme.backgroundColor.opacity(0.6)))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(L("Настроить тему ", "Customize theme ") + s.title)
            }
        }
        .padding(8)
        .background(RoundedRectangle(cornerRadius: 14).fill(theme.secondaryBackgroundColor))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(selected == s.id ? theme.accentColor : Color.clear, lineWidth: 2))
    }

    private func fontSummary(_ s: AvraStyle) -> String {
        let set = Set(AvraThemeCustom.Part.allCases.map { AvraThemeCustom.font($0, s) })
        if set.count == 1, let one = set.first { return one == AvraThemeCustom.system ? L("Системный", "System") : one }
        return L("Шрифтов: \(set.count)", "\(set.count) fonts")
    }
}
