import Foundation

/// Avragram texts follow the app language (Telegram's, which defaults to the system one): Russian when
/// it is Russian, English otherwise. Set from presentationData.strings.baseLanguageCode wherever an
/// Avragram screen opens; before that (the launch video) the system language is used.
public enum AvraL10n {
    public static var languageCode: String = Locale.preferredLanguages.first ?? "en"
    public static var isRussian: Bool { languageCode.lowercased().hasPrefix("ru") }
}

/// A text in both languages: L("Привет", "Hello").
func L(_ ru: String, _ en: String) -> String {
    AvraL10n.isRussian ? ru : en
}
