import SwiftUI

/// Décor de l'accueil et de l'attente, comme sur Android (`PosterWall.kt`) :
/// un mur d'affiches incliné qui défile lentement, une colonne sur deux vers
/// le haut, et se fond dans le fond de l'app vers le bas. `posters` : les
/// affiches en tendance ; tant qu'il n'y en a pas assez (chargement, pas de
/// réseau), le mur est dessiné. Avec « Réduire les animations », il est fixe.
///
/// Le défilement est une seule animation de décalage par colonne, répétée
/// sans fin : rien n'est recalculé à chaque image.
struct PosterWall: View {
    let posters: [URL]

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var drift: CGFloat = 0

    private static let columns = 4
    private static let wallScale: CGFloat = 1.4
    private static let gap: CGFloat = 12
    private static let tilt = Angle.degrees(-9)
    private static let loopSeconds: Double = 90
    private static let stillDrift: CGFloat = 0.2
    /// En dessous, le mur réel se répéterait trop : on garde le mur dessiné.
    private static let minPosters = 8

    private var realWall: Bool { posters.count >= Self.minPosters }

    var body: some View {
        GeometryReader { proxy in
            let wallWidth = proxy.size.width * Self.wallScale
            let wallHeight = proxy.size.height * Self.wallScale
            let tileWidth = (wallWidth - Self.gap * CGFloat(Self.columns - 1)) / CGFloat(Self.columns)
            let period = tileWidth * 1.5 + Self.gap
            let perColumn = realWall ? max(posters.count / Self.columns, 1) : WallPalette.tints.count
            // Assez de répétitions pour couvrir l'écran incliné, plus une qui entre.
            let visible = Int(wallHeight / period) + 2
            let count = (visible / perColumn + 2) * perColumn
            let loop = period * CGFloat(perColumn)

            HStack(alignment: .top, spacing: Self.gap) {
                ForEach(0..<Self.columns, id: \.self) { column in
                    let rising = column.isMultiple(of: 2)
                    VStack(spacing: Self.gap) {
                        ForEach(0..<count, id: \.self) { row in
                            tile(column: column, row: row, perColumn: perColumn, width: tileWidth)
                        }
                    }
                    .frame(width: tileWidth, height: wallHeight, alignment: .top)
                    .offset(y: rising ? -loop + drift * loop : -drift * loop)
                }
            }
            .frame(width: wallWidth, height: wallHeight, alignment: .top)
            .rotationEffect(Self.tilt)
            .position(x: proxy.size.width / 2, y: proxy.size.height / 2)
        }
        .clipped()
        .overlay { WallVeil() }
        .background(HeyTheme.background)
        .ignoresSafeArea()
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onAppear(perform: startDrift)
        .onChange(of: reduceMotion) { startDrift() }
    }

    @ViewBuilder
    private func tile(column: Int, row: Int, perColumn: Int, width: CGFloat) -> some View {
        let shape = RoundedRectangle(cornerRadius: 18, style: .continuous)
        Group {
            if realWall {
                RemoteImage(url: posters[(column * perColumn + row % perColumn) % posters.count])
            } else {
                DrawnPoster(tint: WallPalette.tints[(column * 3 + row) % WallPalette.tints.count])
            }
        }
        .frame(width: width, height: width * 1.5)
        .clipShape(shape)
    }

    /// Une boucle fait défiler une répétition entière de la colonne : la reprise ne se voit pas.
    private func startDrift() {
        var still = Transaction()
        still.disablesAnimations = true
        withTransaction(still) { drift = reduceMotion ? Self.stillDrift : 0 }
        guard !reduceMotion else { return }
        // Au tour suivant : l'animation part bien de 0, sinon la reprise saute.
        DispatchQueue.main.async {
            withAnimation(.linear(duration: Self.loopSeconds).repeatForever(autoreverses: false)) {
                drift = 1
            }
        }
    }
}

/// Voile qui monte du bas, et halos de couleur : le texte ne se pose jamais sur les affiches.
private struct WallVeil: View {
    var body: some View {
        ZStack {
            LinearGradient(
                stops: [
                    .init(color: HeyTheme.background.opacity(0.2), location: 0),
                    .init(color: HeyTheme.background.opacity(0.55), location: 0.3),
                    .init(color: HeyTheme.background.opacity(0.88), location: 0.48),
                    .init(color: HeyTheme.background, location: 1),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
            GeometryReader { proxy in
                let longest = max(proxy.size.width, proxy.size.height)
                RadialGradient(
                    colors: [HeyTheme.primary.opacity(0.35), .clear],
                    center: UnitPoint(x: 0.1, y: 0.95),
                    startRadius: 0,
                    endRadius: longest * 0.6
                )
                RadialGradient(
                    colors: [HeyTheme.accent.opacity(0.3), .clear],
                    center: UnitPoint(x: 0.95, y: 0.7),
                    startRadius: 0,
                    endRadius: longest * 0.55
                )
            }
        }
    }
}

/// Affiche dessinée (des dégradés), en attendant les vraies.
private struct DrawnPoster: View {
    let tint: (top: Color, bottom: Color)

    var body: some View {
        GeometryReader { proxy in
            let size = proxy.size
            ZStack(alignment: .topLeading) {
                LinearGradient(colors: [tint.top, tint.bottom], startPoint: .topLeading, endPoint: .bottom)
                RadialGradient(
                    colors: [tint.top.mix(with: .white, by: 0.45).opacity(0.55), .clear],
                    center: UnitPoint(x: 0.68, y: 0.32),
                    startRadius: 0,
                    endRadius: size.width * 0.62
                )
                LinearGradient(
                    stops: [.init(color: .white.opacity(0.18), location: 0), .init(color: .clear, location: 0.3)],
                    startPoint: .top,
                    endPoint: .bottom
                )
                Capsule()
                    .fill(Color.black.opacity(0.28))
                    .frame(width: size.width * 0.62, height: size.height * 0.05)
                    .offset(x: size.width * 0.12, y: size.height * 0.8)
            }
        }
    }
}

/// Teintes des affiches dessinées, du haut vers le bas de chacune (les mêmes qu'Android).
private enum WallPalette {
    static let tints: [(top: Color, bottom: Color)] = [
        (Color(hex: 0x2A4F9E), Color(hex: 0x0E1630)),
        (Color(hex: 0xB4475A), Color(hex: 0x3A1430)),
        (Color(hex: 0x2E8C83), Color(hex: 0x0C2A2E)),
        (Color(hex: 0xD9893B), Color(hex: 0x4A1F12)),
        (Color(hex: 0x6B4FD8), Color(hex: 0x1B1446)),
        (Color(hex: 0x3C7A4F), Color(hex: 0x0E2117)),
    ]
}
