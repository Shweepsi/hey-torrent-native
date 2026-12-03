import SwiftUI
import UIKit

/// Jetons visuels de HeyWatchlist, les mêmes qu'Android (`HeyTheme.kt`), en
/// clair et en sombre : l'app suit le réglage du téléphone.
///
/// Le verre lui-même vient du Liquid Glass d'iOS 26 (`glassEffect`) : on ne
/// recrée ni flou ni bordure à la main, on fournit seulement la palette.
enum HeyTheme {
    /// Bleu principal, aussi la couleur d'accent de l'app (`AccentColor`).
    static let primary = Color(light: 0x1A66CC, dark: 0x4F9CF7)
    /// Fond de l'app (aussi `Background` du catalogue, pour le lancement).
    static let background = Color(light: 0xF3F5FA, dark: 0x0C0C0F)
    /// Violet d'appoint, pour les halos du décor.
    static let accent = Color(light: 0xB9A8FF, dark: 0x7C5CFF)
    /// État « terminé » ou « disponible ».
    static let success = Color(light: 0x12703F, dark: 0x5FD49A)
    /// État « en cours ».
    static let warning = Color(light: 0x8A5300, dark: 0xF2B65A)
    /// Texte d'erreur.
    static let error = Color(light: 0xB3261E, dark: 0xFF8A80)
    /// Aplat des cartes et pastilles (`glassFill` d'Android, sans flou) : il
    /// se répète dans des listes qui défilent.
    static let fill = Color(light: 0xFFFFFF, lightAlpha: 0.55, dark: 0xFFFFFF, darkAlpha: 0.09)
    /// Filet autour d'une affiche, d'une carte ou d'une pastille (`glassBorder`).
    static let stroke = Color(light: 0x121317, lightAlpha: 0.12, dark: 0xFFFFFF, darkAlpha: 0.2)
    /// Dégradé et texte posés sur une image : sombres dans les deux thèmes,
    /// comme Android (`Scrim.kt`), pour que le texte reste lisible.
    static let scrim = Color(hex: 0x0C0C0F)
    static let onScrim = Color(hex: 0xF5F5F8)

    /// Hauteur du bouton « Continuer avec Apple ». Les boutons en verre posés
    /// dessous la prennent aussi (docs/DESIGN.md, « Finition »).
    static let appleButtonHeight: CGFloat = 50
    /// Hauteur minimale du libellé d'un bouton en verre de grande taille
    /// (`.controlSize(.large)`) pour atteindre `appleButtonHeight` : cette taille
    /// mesure 44,5 pt pour une ligne de texte, soit 5,5 pt de moins.
    static let besideAppleLabelHeight: CGFloat = 27.5
}

extension Color {
    /// Couleur sRGB opaque à partir d'une valeur 0xRRGGBB.
    init(hex: UInt32) {
        self.init(uiColor: UIColor(hex: hex, alpha: 1))
    }

    /// Couleur qui suit le thème clair ou sombre du téléphone.
    init(light: UInt32, lightAlpha: CGFloat = 1, dark: UInt32, darkAlpha: CGFloat = 1) {
        self.init(uiColor: UIColor { traits in
            traits.userInterfaceStyle == .dark
                ? UIColor(hex: dark, alpha: darkAlpha)
                : UIColor(hex: light, alpha: lightAlpha)
        })
    }
}

private extension UIColor {
    convenience init(hex: UInt32, alpha: CGFloat) {
        self.init(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: alpha
        )
    }
}

/// Fond commun des écrans, comme Android (`AppBackdrop`) : le fond de l'app et
/// deux halos de couleur, que le verre laisse deviner.
struct HeyBackground: View {
    var body: some View {
        GeometryReader { proxy in
            let longest = max(proxy.size.width, proxy.size.height)
            ZStack {
                HeyTheme.background
                RadialGradient(
                    colors: [HeyTheme.primary.opacity(0.45), .clear],
                    center: UnitPoint(x: 0.15, y: 0.18),
                    startRadius: 0,
                    endRadius: longest * 0.6
                )
                RadialGradient(
                    colors: [HeyTheme.accent.opacity(0.35), .clear],
                    center: UnitPoint(x: 0.9, y: 0.85),
                    startRadius: 0,
                    endRadius: longest * 0.7
                )
            }
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }
}
