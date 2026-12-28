import SwiftUI
import UIKit

/// Images déjà décodées, gardées en mémoire : une affiche qui revient à l'écran
/// (défilement, changement d'onglet, retour d'une fiche) s'affiche dès la
/// première image, sans repasser par le fond uni puis un fondu (clignotement).
@MainActor
private enum ImageMemory {
    static let cache: NSCache<NSURL, UIImage> = {
        let cache = NSCache<NSURL, UIImage>()
        cache.totalCostLimit = 96 * 1024 * 1024
        return cache
    }()
}

/// Image distante dont l'adresse vient du cœur (jamais construite ici).
///
/// Lue par `URLSession.shared`, donc par `URLCache.shared`, que l'app agrandit
/// au lancement (`HeyWatchlistApp`) pour que les affiches déjà vues reviennent
/// du disque ; puis gardée décodée en mémoire. Seule une image qui arrive du
/// réseau ou du disque apparaît en fondu. Pas d'adresse, ou échec : un fond uni
/// et une icône, jamais un trou.
struct RemoteImage: View {
    let url: URL?
    var fallbackSymbol = "film"

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var loaded: (url: URL, image: UIImage)?
    @State private var failed: URL?

    var body: some View {
        ZStack {
            // Pendant qu'une nouvelle adresse se lit (aperçu de la liste, puis fiche), l'image
            // d'avant reste affichée : sans elle, un fond vide clignotait entre les deux.
            if let image = current ?? (failed == url ? nil : loaded?.image) {
                Image(uiImage: image).resizable().scaledToFill()
            } else if url == nil || failed == url {
                Image(systemName: fallbackSymbol)
                    .font(.title2)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(HeyTheme.fill)
            } else {
                HeyTheme.fill
            }
        }
        .task(id: url) { await load() }
    }

    /// L'image de l'adresse actuelle, si elle est déjà là.
    private var current: UIImage? {
        guard let url else { return nil }
        if let loaded, loaded.url == url { return loaded.image }
        return ImageMemory.cache.object(forKey: url as NSURL)
    }

    private func load() async {
        guard let url, current == nil else { return }
        do {
            let (data, _) = try await URLSession.shared.data(from: url)
            guard let decoded = UIImage(data: data) else {
                failed = url
                return
            }
            // Décodée hors du fil principal : le défilement ne saccade pas.
            let image = await decoded.byPreparingForDisplay() ?? decoded
            guard !Task.isCancelled else { return }
            let cost = Int(image.size.width * image.size.height * image.scale * image.scale) * 4
            ImageMemory.cache.setObject(image, forKey: url as NSURL, cost: cost)
            withAnimation(reduceMotion ? nil : .easeIn(duration: 0.2)) {
                loaded = (url, image)
            }
        } catch {
            // Vue quittée avant la fin : rien à signaler.
            if !Task.isCancelled { failed = url }
        }
    }
}

extension View {
    /// Image découpée par `shape`, avec un filet de 1 point à l'intérieur du bord,
    /// couleur des bordures du thème : une image claire ne se fond plus dans un fond
    /// clair (docs/DESIGN.md, « Finition »). Trait de 2 coupé par la forme :
    /// `ConcentricRectangle` n'a pas `strokeBorder`. Jamais sur un fond plein cadre.
    func imageEdge(_ shape: some Shape) -> some View {
        overlay { shape.stroke(HeyTheme.stroke, lineWidth: 2) }
            .clipShape(shape)
    }
}

/// Affiche en 2:3, coins arrondis et filet clair. Aucun texte à même l'image :
/// seule une pastille (« Vu », « Sur Plex », « Demandé », dans cet ordre), sur
/// son fond sombre opaque, ou le petit marque-page d'un titre de la watchlist
/// personnelle d'un compte libre.
struct PosterView: View {
    let url: URL?
    var onPlex = false
    /// Titre demandé, pas encore disponible.
    var waiting = false
    /// Titre déjà vu (tous les comptes), ou dans la watchlist d'un compte libre.
    var mark: PosterMark?
    /// La marque en icône seule (vignette d'une liste, trop étroite pour le mot).
    var compactMark = false
    /// Affiche posée dans une carte qui déclare sa forme (`containerShape`) :
    /// ses coins suivent ceux de la carte (rayon de la carte moins la marge).
    var concentric = false

    var body: some View {
        if concentric {
            framed(ConcentricRectangle(corners: .concentric, isUniform: true))
        } else {
            framed(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
    }

    private func framed(_ shape: some Shape) -> some View {
        Color.clear
            .aspectRatio(2.0 / 3.0, contentMode: .fit)
            .overlay { RemoteImage(url: url) }
            .imageEdge(shape)
            .overlay(alignment: .topLeading) {
                // « Vu » d'abord : la personne l'a dit.
                if mark == .seen {
                    markBadge
                } else if onPlex {
                    OnPlexBadge().padding(6)
                } else if waiting {
                    PosterBadge(text: "badge.waiting", systemImage: "clock").padding(6)
                } else {
                    markBadge
                }
            }
            .accessibilityHidden(true)
    }

    @ViewBuilder
    private var markBadge: some View {
        if let mark {
            PosterMarkView(mark: mark, compact: compactMark).padding(compactMark ? 4 : 6)
        }
    }
}

/// Ce que la personne voit sur l'affiche d'un titre de sa watchlist : « Vu »
/// s'il est déjà vu (tous les comptes), un marque-page s'il est dans sa
/// watchlist personnelle (compte libre seulement : en mode Plex, « Sur Plex » et
/// « Demandé » parlent).
enum PosterMark: Equatable {
    case seen
    case saved

    /// Le mot que VoiceOver dit à la place de l'affiche, muette.
    var spokenLabel: LocalizedStringKey {
        switch self {
        case .seen: "badge.seen"
        case .saved: "watchlist.inList"
        }
    }
}

/// Pastille « Vu » (icône et texte), ou, pour une vignette ou un titre à voir,
/// une petite pastille ronde sans texte : le marque-page de la watchlist.
struct PosterMarkView: View {
    let mark: PosterMark
    var compact = false

    var body: some View {
        switch mark {
        case .seen where !compact:
            PosterBadge(text: "badge.seen", systemImage: "eye")
        case .seen:
            dot(systemImage: "eye")
        case .saved:
            dot(systemImage: "bookmark.fill")
        }
    }

    private func dot(systemImage: String) -> some View {
        Image(systemName: systemImage)
            .font(.system(size: 10, weight: .bold))
            .foregroundStyle(.white)
            .frame(width: 22, height: 22)
            .background(Color(red: 0.05, green: 0.05, blue: 0.06), in: Circle())
    }
}

extension Title {
    /// Demandé par soi (ou en cours de téléchargement), pas encore sur Plex.
    /// Seulement ses propres demandes : voir celles des autres dissuaderait
    /// d'ajouter le titre, et donc d'être prévenu de son arrivée.
    @MainActor
    func isWaiting(in watchlist: WatchlistModel?) -> Bool {
        guard !onPlex else { return false }
        guard let state = watchlist?.entry(for: ref)?.state else { return false }
        return state == .requested || state == .inProgress
    }

    /// La marque de ce titre, d'après la watchlist : vu, ou (compte libre) à voir.
    @MainActor
    func posterMark(in watchlist: WatchlistModel?) -> PosterMark? {
        guard let watchlist, let entry = watchlist.entry(for: ref) else { return nil }
        if entry.watched { return .seen }
        return watchlist.plexMode ? nil : .saved
    }
}

extension [Title] {
    /// Sans les titres marqués « Vu » : Découvrir ne les propose pas, la recherche les garde.
    @MainActor
    func unseen(in watchlist: WatchlistModel?) -> [Title] {
        guard let seen = watchlist?.seenRefs, !seen.isEmpty else { return self }
        return filter { !seen.contains($0.ref) }
    }
}

/// Pastille « Sur Plex » posée sur une affiche. Fond uni, pas de verre : elle
/// se répète dans des listes qui défilent.
struct OnPlexBadge: View {
    var body: some View {
        PosterBadge(text: "badge.onPlex", systemImage: "play.fill")
    }
}

/// Pastille d'une affiche (« Sur Plex », « Demandé ») : même style pour toutes.
struct PosterBadge: View {
    let text: LocalizedStringKey
    let systemImage: String

    var body: some View {
        Label(text, systemImage: systemImage)
            .font(.caption.weight(.semibold))
            .foregroundStyle(.white)
            .padding(.horizontal, 7)
            .padding(.vertical, 3)
            .background(Color(red: 0.05, green: 0.05, blue: 0.06), in: Capsule())
    }
}

/// Sert de départ au zoom vers la fiche ; `source` distingue deux vignettes du
/// même titre présentes à l'écran (deux rangées, par exemple).
struct TitleRoute: Hashable {
    let title: Title
    let source: String

    init(_ title: Title, in context: String) {
        self.title = title
        source = "\(context).\(title.kind).\(title.ref.id)"
    }
}

/// Affiche, nom et « Film · 2024 » : touchée, elle ouvre la fiche. Le texte est
/// sous l'affiche, jamais dessus (docs/DESIGN.md, règle 3).
struct PosterCard: View {
    let title: Title
    let context: String
    let zoom: Namespace.ID
    /// Légende sous le nom ; par défaut « Film · 2024 ».
    var caption: String?
    /// Pastilles sur l'affiche ; inutiles dans la grille des « Vus ».
    var badged = true

    @Environment(WatchlistModel.self) private var watchlist: WatchlistModel?

    private var waiting: Bool { badged && title.isWaiting(in: watchlist) }
    private var mark: PosterMark? { badged ? title.posterMark(in: watchlist) : nil }

    var body: some View {
        let route = TitleRoute(title, in: context)
        NavigationLink(value: route) {
            VStack(alignment: .leading, spacing: 8) {
                PosterView(url: title.posterURL, onPlex: title.onPlex, waiting: waiting, mark: mark)
                    .matchedTransitionSource(id: route.source, in: zoom)
                // Hauteur fixe (deux lignes de titre, une de légende) : la rangée ne
                // saute pas. L'année suit le titre, la place libre reste en bas.
                ZStack(alignment: .topLeading) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: " ").font(.subheadline.weight(.semibold))
                            .lineLimit(2, reservesSpace: true)
                        Text(verbatim: " ").font(.caption)
                    }
                    .hidden()
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: title.name)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.primary)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)
                        Text(verbatim: caption ?? title.caption)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .topLeading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        // Appui long, comme partout sur iOS : aperçu de l'affiche et raccourcis de la
        // watchlist. Une série se demande depuis sa fiche (choix des saisons).
        .contextMenu {
            if let watchlist {
                if watchlist.entry(for: title.ref) != nil {
                    Button(role: .destructive) {
                        Task { await watchlist.remove(title.ref) }
                    } label: {
                        Label("watchlist.remove", systemImage: "minus.circle")
                    }
                } else if title.kind == .movie && !title.onPlex {
                    Button {
                        Task { await watchlist.add(title, seasons: nil) }
                    } label: {
                        Label("watchlist.add", systemImage: "plus")
                    }
                }
            }
        } preview: {
            PosterView(url: title.posterURL, onPlex: title.onPlex, waiting: waiting, mark: mark)
                .frame(width: 240)
        }
        // L'affiche est muette pour VoiceOver : la pastille se dit ici.
        .accessibilityValue(
            mark == .seen ? Text("badge.seen")
                : title.onPlex ? Text("badge.onPlex")
                : waiting ? Text("badge.waiting")
                : mark.map { Text($0.spokenLabel) } ?? Text(verbatim: "")
        )
    }
}

/// Rangée horizontale d'affiches.
struct PosterRow: View {
    static let cardWidth: CGFloat = 124

    let titles: [Title]
    let context: String
    let zoom: Namespace.ID
    var caption: (Title) -> String = \.caption

    var body: some View {
        ScrollView(.horizontal) {
            LazyHStack(alignment: .top, spacing: 12) {
                ForEach(titles) { title in
                    PosterCard(title: title, context: context, zoom: zoom, caption: caption(title))
                        .frame(width: Self.cardWidth)
                }
            }
            .padding(.horizontal, 20)
        }
        .scrollIndicators(.hidden)
    }
}

/// Note sur 10 avec une étoile, comme Android (`RatingBadge`) ; rien tant que
/// personne n'a voté.
struct RatingLabel: View {
    let title: Title
    var font: Font = .caption
    /// « 8,1 / 10 », ou « 8,1 » seul : l'étoile suffit sur la fiche.
    var outOfTen = true

    var body: some View {
        if let rating = title.ratingText {
            Label {
                if outOfTen {
                    Text("rating.outOfTen \(rating)")
                } else {
                    Text(verbatim: rating)
                }
            } icon: {
                Image(systemName: "star.fill").foregroundStyle(Color(hex: 0xFFC857))
            }
            .labelStyle(RatingLabelStyle())
            .font(font)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text("detail.rating \(rating)"))
        }
    }
}

private struct RatingLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 4) {
            configuration.icon
            configuration.title
        }
    }
}
