import SwiftUI

/// Garde la barre d'onglets déployée (`true`) ou la laisse se réduire au
/// défilement (`false`). Fournie par `MainTabView`.
struct TabBarReveal {
    var keepExpanded: (Bool) -> Void = { _ in }
}

extension EnvironmentValues {
    @Entry var tabBarReveal = TabBarReveal()
}

extension View {
    /// À poser sur le `ScrollView` vertical d'un onglet : la barre réduite en
    /// descendant se redéploie dès qu'on remonte un peu, sans attendre le haut.
    func revealsTabBarOnScrollUp() -> some View {
        modifier(RevealTabBarOnScrollUp())
    }
}

/// Distance de remontée (en points) qui redéploie la barre.
private let revealDistance: CGFloat = 24

private struct RevealTabBarOnScrollUp: ViewModifier {
    @Environment(\.tabBarReveal) private var reveal
    @State private var upDistance: CGFloat = 0

    func body(content: Content) -> some View {
        content.onScrollGeometryChange(for: CGFloat.self) { geometry in
            // Décalage borné au contenu : le rebond en bas de liste ne compte pas comme une remontée.
            let top = -geometry.contentInsets.top
            let bottom = max(top, geometry.contentSize.height + geometry.contentInsets.bottom - geometry.containerSize.height)
            return min(max(geometry.contentOffset.y, top), bottom) - top
        } action: { old, new in
            if new <= 0 {
                // En haut : le système redéploie déjà la barre.
                upDistance = 0
                reveal.keepExpanded(false)
            } else if new < old {
                upDistance += old - new
                if upDistance >= revealDistance { reveal.keepExpanded(true) }
            } else {
                upDistance = 0
                reveal.keepExpanded(false)
            }
        }
    }
}
