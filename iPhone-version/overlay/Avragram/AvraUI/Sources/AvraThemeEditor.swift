import Foundation
import SwiftUI
import SGSwiftUI
import AccountContext
import Display
import UIKit

/// Theme ⚙︎ (mock-up variant B): a live piece of chat in this theme on top, part tabs, font tiles, and
/// buttons for corners, animations, wallpapers and sounds.
struct AvraThemeEditorScreen: View {
    let context: AccountContext
    let style: AvraStyle
    @Environment(\.sgTheme) var theme
    @Environment(\.sgNavigation) var navigation
    @State var part: AvraThemeCustom.Part = .titles
    @State var fonts: [AvraThemeCustom.Part: String] = [:]
    @State var radius: Double = 16
    @State var background = "none"
    @State var appear = "default"
    @State var sheet: Int? = nil   // 1 corners, 2 animations
    @State var restartNote = false

    private var isActive: Bool { UserDefaults.standard.string(forKey: AvraAppearance.styleKey) == style.id }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                AvraThemePreview(style: style, fonts: fonts, radius: CGFloat(radius), background: background, appear: appear)
                    .frame(height: 280)

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(AvraThemeCustom.Part.allCases) { p in
                            Button(action: { part = p; AvraHaptics.tap() }) {
                                Text(p.title).font(.subheadline.weight(.medium))
                                    .padding(.horizontal, 14).frame(height: 36)
                                    .background(Capsule().fill(part == p ? theme.accentColor : theme.secondaryBackgroundColor))
                                    .foregroundColor(part == p ? .white : theme.primaryTextColor)
                            }.buttonStyle(.plain)
                        }
                    }
                }

                LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                    fontTile(AvraThemeCustom.system, L("Системный", "System"))
                    ForEach(AvraFonts.families, id: \.self) { f in fontTile(f, f) }
                }

                HStack(spacing: 8) {
                    toolButton("◐", L("Скругление", "Corners")) { sheet = 1 }
                    toolButton("✦", L("Анимации", "Animations")) { sheet = 2 }
                }
                HStack(spacing: 8) {
                    toolButton("▦", L("Обои", "Wallpaper")) {
                        navigation?.push(title: L("Обои", "Wallpaper")) { AvraWallpaperScreen(style: style) }
                    }
                    toolButton("🔔", L("Звуки", "Sounds")) {
                        navigation?.push(title: L("Звуки", "Sounds")) { AvraMessageSoundsScreen(theme: style) }
                    }
                }

                if restartNote {
                    Text(L("Шрифты сменятся после перезапуска Avragram: смахни приложение из списка открытых и открой снова.", "Fonts change after Avragram restarts: swipe the app away in the app switcher and open it again."))
                        .font(.footnote).padding(12).frame(maxWidth: .infinity, alignment: .leading)
                        .background(RoundedRectangle(cornerRadius: 12).fill(theme.accentColor.opacity(0.15)))
                }

                Button(L("Сбросить настройки темы", "Reset this theme"), role: .destructive) {
                    AvraThemeCustom.reset(style)
                    load()
                    commit()
                }
                .frame(maxWidth: .infinity)
                .padding(.top, 4)
            }
            .padding(16)
        }
        .background(theme.backgroundColor.ignoresSafeArea())
        .onAppear { load() }
        .sheet(item: Binding(get: { sheet.map { AvraPickKind(id: $0) } }, set: { sheet = $0?.id })) { kind in
            if kind.id == 1 { cornersSheet } else { AvraThemeAnimationsSheet(style: style, onChange: { load(); commit() }) }
        }
        .sgNavigationTitle(style.title)
    }

    private func load() {
        var f: [AvraThemeCustom.Part: String] = [:]
        for p in AvraThemeCustom.Part.allCases { f[p] = AvraThemeCustom.font(p, style) }
        fonts = f
        radius = Double(AvraThemeCustom.radius(style))
        background = AvraThemeCustom.anim(.background, style)
        appear = AvraThemeCustom.anim(.appear, style)
    }

    /// Changes of the active theme apply at once (fonts after a restart).
    private func commit() {
        guard isActive else { return }
        if AvraThemeCustom.writeEffective(style) { restartNote = true }
        AvraAppearance.setBubbleRadius(AvraThemeCustom.radius(style), context: context)
    }

    private func fontTile(_ family: String, _ title: String) -> some View {
        let on = fonts[part] == family
        return Button(action: {
            AvraThemeCustom.setFont(part, style, family)
            fonts[part] = family
            AvraHaptics.tap()
            commit()
        }) {
            Text(title)
                .font(family == AvraThemeCustom.system ? .system(size: 17) : .custom(family, size: 17))
                .lineLimit(1).minimumScaleFactor(0.6)
                .foregroundColor(theme.primaryTextColor)
                .frame(maxWidth: .infinity).frame(height: 54)
                .background(RoundedRectangle(cornerRadius: 12).fill(theme.secondaryBackgroundColor))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(on ? theme.accentColor : Color.clear, lineWidth: 2))
        }.buttonStyle(.plain)
    }

    private func toolButton(_ icon: String, _ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(icon + "  " + title).font(.subheadline.weight(.medium))
                .foregroundColor(theme.primaryTextColor)
                .frame(maxWidth: .infinity).frame(height: 46)
                .background(RoundedRectangle(cornerRadius: 12).fill(theme.secondaryBackgroundColor))
        }.buttonStyle(.plain)
    }

    private var cornersSheet: some View {
        NavigationView {
            Form {
                Section(header: Text(L("Скругление пузырей: \(Int(radius))", "Bubble corners: \(Int(radius))"))) {
                    Slider(value: $radius, in: 0...17, step: 1, onEditingChanged: { editing in
                        if !editing {
                            AvraThemeCustom.setRadius(style, Int32(radius))
                            commit()
                        }
                    })
                    AvraThemePreview(style: style, fonts: fonts, radius: CGFloat(radius), background: "none", appear: "default", compact: true)
                        .frame(height: 140)
                }
            }
            .navigationTitle(L("Скругление", "Corners"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(L("Готово", "Done")) { sheet = nil } } }
        }
    }
}

/// The four animation choices of a theme.
struct AvraThemeAnimationsSheet: View {
    let style: AvraStyle
    let onChange: () -> Void
    @Environment(\.presentationMode) var presentationMode
    @State var values: [AvraThemeCustom.Anim: String] = [:]

    var body: some View {
        NavigationView {
            Form {
                ForEach(AvraThemeCustom.Anim.allCases) { a in
                    Section(header: Text(a.title)) {
                        ForEach(a.options, id: \.0) { option in
                            Button(action: {
                                AvraThemeCustom.setAnim(a, style, option.0)
                                values[a] = option.0
                                onChange()
                            }) {
                                HStack {
                                    Text(option.1)
                                    Spacer()
                                    if values[a] == option.0 { Image(systemName: "checkmark") }
                                }
                            }
                        }
                    }
                }
                Section(footer: Text(L("В режиме энергосбережения живой фон останавливается.", "The live background stops in Low Power Mode."))) { EmptyView() }
            }
            .navigationTitle(L("Анимации", "Animations"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(L("Готово", "Done")) { presentationMode.wrappedValue.dismiss() } } }
            .onAppear {
                var v: [AvraThemeCustom.Anim: String] = [:]
                for a in AvraThemeCustom.Anim.allCases { v[a] = AvraThemeCustom.anim(a, style) }
                values = v
            }
        }
    }
}

/// A small chat in the theme: header in the titles font, bubbles in the messages font and corners,
/// time in the time font, the live background on top of the wallpaper.
struct AvraThemePreview: View {
    let style: AvraStyle
    let fonts: [AvraThemeCustom.Part: String]
    let radius: CGFloat
    let background: String
    let appear: String
    var compact = false
    @State private var shown = false

    private func font(_ part: AvraThemeCustom.Part, _ size: CGFloat, _ weight: SwiftUI.Font.Weight = .regular) -> SwiftUI.Font {
        let f = fonts[part] ?? style.font
        return f == AvraThemeCustom.system ? .system(size: size, weight: weight) : .custom(f, size: size).weight(weight)
    }

    var body: some View {
        let text = style.dark ? Color.white : Color.black
        ZStack {
            LinearGradient(colors: style.wallpaper.map { AvraAppearance.color($0) }, startPoint: .topLeading, endPoint: .bottomTrailing)
            AvraParticlesView(kind: background, dark: style.dark, accent: AvraAppearance.color(style.accent))
            VStack(alignment: .leading, spacing: 8) {
                if !compact {
                    HStack(spacing: 10) {
                        Circle().fill(AvraAppearance.color(style.accent)).frame(width: 32, height: 32)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(L("Маша", "Masha")).font(font(.titles, 16, .semibold)).foregroundColor(text)
                            Text(L("в сети", "online")).font(font(.ui, 11)).foregroundColor(text.opacity(0.6))
                        }
                        Spacer()
                    }
                    .padding(.bottom, 4)
                }
                bubble(L("завтра контрольная?", "test tomorrow?"), out: false, time: "9:41", text: text, delay: 0)
                bubble(L("ага, в 9:00 ✨", "yep, at 9:00 ✨"), out: true, time: "9:42", text: text, delay: 0.25)
                if !compact {
                    bubble(L("тогда до завтра", "see you then"), out: false, time: "9:42", text: text, delay: 0.5)
                }
                Spacer(minLength: 0)
            }
            .padding(12)
        }
        .clipShape(RoundedRectangle(cornerRadius: 18))
        .onAppear { shown = true }
        .onChange(of: appear) { _ in replay() }
    }

    private func replay() {
        shown = false
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { shown = true }
    }

    @ViewBuilder
    private func bubble(_ s: String, out: Bool, time: String, text: Color, delay: Double) -> some View {
        let fill = out ? AvraAppearance.color(style.outBubble) : (style.dark ? Color.white.opacity(0.12) : Color.white.opacity(0.85))
        let fg = out ? Color.white : text
        HStack {
            if out { Spacer(minLength: 40) }
            HStack(alignment: .bottom, spacing: 6) {
                Text(s).font(font(.messages, 15)).foregroundColor(fg)
                Text(time).font(font(.time, 10)).foregroundColor(fg.opacity(0.6))
            }
            .padding(.horizontal, 10).padding(.vertical, 7)
            .background(RoundedRectangle(cornerRadius: radius).fill(fill))
            .modifier(AvraAppearEffect(kind: appear, shown: shown, delay: delay, glow: AvraAppearance.color(style.accent)))
            if !out { Spacer(minLength: 40) }
        }
    }
}

/// How a message appears, in the preview (the chat uses the same curves natively).
struct AvraAppearEffect: ViewModifier {
    let kind: String
    let shown: Bool
    let delay: Double
    let glow: Color

    func body(content: Content) -> some View {
        switch kind {
        case "fade":
            content.opacity(shown ? 1 : 0).blur(radius: shown ? 0 : 6)
                .animation(.easeOut(duration: 0.6).delay(delay), value: shown)
        case "spring":
            content.scaleEffect(shown ? 1 : 0.4).opacity(shown ? 1 : 0)
                .animation(.spring(response: 0.45, dampingFraction: 0.55).delay(delay), value: shown)
        case "neon":
            content.shadow(color: glow.opacity(shown ? 0 : 0.95), radius: shown ? 0 : 14).opacity(shown ? 1 : 0)
                .animation(.easeOut(duration: 0.7).delay(delay), value: shown)
        case "drop":
            content.offset(y: shown ? 0 : -40).opacity(shown ? 1 : 0)
                .animation(.interpolatingSpring(stiffness: 220, damping: 14).delay(delay), value: shown)
        default:
            content.offset(y: shown ? 0 : 12).opacity(shown ? 1 : 0)
                .animation(.easeOut(duration: 0.25).delay(delay), value: shown)
        }
    }
}

/// The live chat background in SwiftUI (preview). Particles move as a function of time only, so it
/// costs nothing when it is not on screen.
struct AvraParticlesView: View {
    let kind: String
    let dark: Bool
    let accent: Color

    var body: some View {
        if kind == "none" || ProcessInfo.processInfo.isLowPowerModeEnabled {
            Color.clear
        } else {
            TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { timeline in
                Canvas { ctx, size in
                    let t = timeline.date.timeIntervalSinceReferenceDate
                    for p in AvraParticleMath.particles(kind: kind, t: t, size: size, accent: UIColor(accent), dark: dark) {
                        let color = Color(p.color)
                        switch p.shape {
                        case .circle: ctx.fill(Path(ellipseIn: p.rect), with: .color(color))
                        case .petal: ctx.fill(Path(roundedRect: p.rect, cornerRadius: p.rect.width / 2), with: .color(color))
                        case .glyph(let s): ctx.draw(Text(s).font(.system(size: p.rect.height, design: .monospaced)).foregroundColor(color), at: CGPoint(x: p.rect.midX, y: p.rect.midY))
                        }
                    }
                }
            }
            .allowsHitTesting(false)
        }
    }
}
