import SwiftUI

extension View {
    /// Les fiches s'ouvrent par un zoom depuis l'affiche touchée. À poser sur
    /// la racine d'une `NavigationStack` : toutes les affiches de la pile
    /// (rangées, grilles, titres similaires) mènent alors à la même fiche.
    func titleDestination(client: any CatalogClient, zoom: Namespace.ID) -> some View {
        navigationDestination(for: TitleRoute.self) { route in
            TitleDetailView(route: route, client: client, zoom: zoom)
                .navigationTransition(.zoom(sourceID: route.source, in: zoom))
        }
    }
}

/// Fiche plein écran d'un film ou d'une série : fond, affiche, titre, durée,
/// note, genres, synopsis, bande-annonce, plateformes en France, saisons,
/// casting et titres similaires, et l'ajout à la watchlist (une demande).
struct TitleDetailView: View {
    @State private var model: DetailModel
    /// Choix des saisons ouvert, par « Watchlist » ou par « Modifier ».
    @State private var picking = false
    let zoom: Namespace.ID

    @Environment(WatchlistModel.self) private var watchlist

    init(route: TitleRoute, client: any CatalogClient, zoom: Namespace.ID) {
        _model = State(initialValue: DetailModel(title: route.title, client: client))
        self.zoom = zoom
    }

    var body: some View {
        ZStack {
            // Comme Android : l'affiche très floutée et voilée teinte toute la
            // fiche ; elle ne défile pas, le flou n'est calculé qu'une fois.
            AmbientArtwork(url: artwork.posterURL ?? model.shownTitle.posterURL)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    backdrop
                    VStack(alignment: .leading, spacing: 24) {
                        header
                        // En échec, une série se demande entière ; pendant le chargement, le choix attend.
                        WatchlistSection(title: model.shownTitle, seasons: watchlistSeasons, picking: $picking)
                        sections
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 16)
                    .padding(.bottom, 48)
                }
            }
            .scrollIndicators(.hidden)
            .ignoresSafeArea(edges: .top)
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbarVisibility(.hidden, for: .tabBar)
        .task { await model.start() }
        .sheet(item: $model.season) { selection in
            SeasonSheet(model: model, selection: selection)
        }
    }

    private var watchlistSeasons: [SeasonEntry]? {
        switch model.state {
        case .loading: nil
        case .failed: []
        case .loaded(let sheet): sheet.seasons
        }
    }

    // MARK: En-tête

    /// Fond d'écran du titre, qui s'efface dans le fond teinté : aucun texte
    /// dessus. Le fondu suit une courbe douce (plusieurs paliers) : un dégradé
    /// à deux points laisse voir une marche là où l'image finit.
    private var backdrop: some View {
        Color.clear
            .frame(height: 280)
            .overlay {
                // Sans adresse (fiche ouverte depuis la Watchlist, qui n'a que
                // l'affiche), rien : un pictogramme puis l'image clignotait.
                if let url = artwork.backdropURL ?? model.shownTitle.backdropURL {
                    RemoteImage(url: url)
                }
            }
            .overlay {
                // Assombrit sous la barre d'état.
                LinearGradient(
                    colors: [Color.black.opacity(0.45), .clear],
                    startPoint: .top,
                    endPoint: UnitPoint(x: 0.5, y: 0.3)
                )
            }
            .mask {
                LinearGradient(
                    stops: [
                        .init(color: .black, location: 0.4),
                        .init(color: .black.opacity(0.5), location: 0.68),
                        .init(color: .black.opacity(0.15), location: 0.86),
                        .init(color: .clear, location: 1),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
            }
            .clipped()
            .accessibilityHidden(true)
    }

    private var header: some View {
        HStack(alignment: .top, spacing: 16) {
            // L'affiche déborde sur le fond d'écran ; le texte reste sur le fond uni.
            PosterView(url: artwork.posterURL ?? model.shownTitle.posterURL)
                .frame(width: 120)
                .padding(.top, -80)
            VStack(alignment: .leading, spacing: 8) {
                Text(verbatim: model.shownTitle.name)
                    .font(.title.bold())
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                Text(verbatim: model.sheet?.metaLine ?? model.title.caption)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                RatingLabel(title: model.shownTitle, font: .subheadline.weight(.semibold), outOfTen: false)
                if case .loading = model.state {
                    // Place des genres : l'en-tête ne grandit pas à leur arrivée.
                    Text(verbatim: " ")
                        .font(.footnote)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .overlay(alignment: .leading) { SkeletonBlock(cornerRadius: 5).frame(width: 140, height: 12) }
                        .accessibilityHidden(true)
                } else if let genres = model.sheet?.genres, !genres.isEmpty {
                    Text(verbatim: genres.line)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                DetailStatePill(entry: watchlist.entry(for: model.title.ref), onPlex: model.shownTitle.onPlex)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    // MARK: Contenu

    @ViewBuilder
    private var sections: some View {
        switch model.state {
        case .loading:
            if model.title.overview.isEmpty {
                TextSkeleton(lines: 4)
            } else {
                Text(verbatim: model.title.overview)
            }
            SkeletonBlock(cornerRadius: 16).frame(height: 56)
            SkeletonBlock(cornerRadius: 16).frame(height: 96)
        case .failed(let failure):
            if !model.title.overview.isEmpty {
                Text(verbatim: model.title.overview)
            }
            FailureCard(failure: failure) { Task { await model.retry() } }
        case .loaded(let sheet):
            loaded(sheet)
        }
    }

    /// Images de la fiche : celles de la liste d'où l'on vient, gardées toute la visite.
    /// Passer aux images plus grandes de la fiche les rechargeait et les faisait clignoter.
    private var artwork: Title { model.title }

    /// Lien Plex d'un titre présent sur Plex, une fois lu.
    private var plexLink: URL? { model.shownTitle.onPlex ? model.plexLink : nil }

    @ViewBuilder
    private func loaded(_ sheet: TitleSheet) -> some View {
        if sheet.stale {
            StaleBanner()
        }
        if sheet.title.overview.isEmpty {
            Text("detail.overview.none").foregroundStyle(.secondary)
        } else {
            Text(verbatim: sheet.title.overview)
        }
        if !sheet.directors.isEmpty {
            credits(of: sheet)
        }
        // Plateformes : compte libre seulement (le cœur ne les donne pas en mode Plex).
        if sheet.watch != nil || sheet.trailerURL != nil || plexLink != nil {
            WatchSection(watch: sheet.watch, trailer: sheet.trailerURL, plexLink: plexLink)
        }
        if !sheet.seasons.isEmpty {
            SeasonsSection(seasons: sheet.seasons, onEdit: editSeasons) { entry in
                Task { await model.openSeason(entry) }
            }
        }
        if !sheet.cast.isEmpty {
            CastSection(cast: sheet.cast)
        }
        if !sheet.collection.isEmpty {
            TitlesSection(header: "detail.collection", titles: sheet.collection, context: "collection", parent: sheet.title.ref, zoom: zoom)
        }
        if !sheet.similar.isEmpty {
            TitlesSection(header: "detail.similar", titles: sheet.similar, context: "similar", parent: sheet.title.ref, zoom: zoom)
        }
    }

    /// Série à voir : ses saisons se changent. Un appui pendant un envoi est ignoré.
    private var editSeasons: (() -> Void)? {
        guard let entry = watchlist.entry(for: model.title.ref), !entry.watched else { return nil }
        return {
            if !watchlist.busy.contains(entry.ref) { picking = true }
        }
    }

    private func credits(of sheet: TitleSheet) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            switch sheet.title.kind {
            case .movie:
                Text("detail.directors.movie").font(.subheadline).foregroundStyle(.secondary)
            case .series:
                Text("detail.directors.series").font(.subheadline).foregroundStyle(.secondary)
            }
            Text(verbatim: sheet.directors.joined(separator: ", ")).font(.body.weight(.semibold))
        }
        .accessibilityElement(children: .combine)
    }
}

// MARK: Sections

private struct SectionHeader: View {
    let key: LocalizedStringKey

    init(_ key: LocalizedStringKey) {
        self.key = key
    }

    var body: some View {
        Text(key)
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
    }
}

/// « Où regarder » (sans ce titre s'il n'y a que des boutons) : « Regarder sur Plex » et la bande-annonce côte à côte (ou
/// l'un sous l'autre s'ils ne tiennent pas),
/// puis, pour un compte libre, les plateformes en France (abonnement, gratuit,
/// location ou achat ; les logos ne s'ouvrent pas, TMDB impose la mention de
/// JustWatch).
private struct WatchSection: View {
    let watch: WatchOffers?
    let trailer: URL?
    let plexLink: URL?

    @Environment(\.openURL) private var openURL

    @ViewBuilder
    private var buttons: some View {
        if let plexLink {
            // L'app Plex si elle prend le lien, sinon le navigateur.
            Link(destination: plexLink) {
                Label("detail.openInPlex", systemImage: "play.fill")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .controlSize(.large)
        }
        if let trailer {
            Button {
                openURL(trailer)
            } label: {
                Label("detail.trailer", systemImage: "play.fill")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .controlSize(.large)
            .accessibilityHint(Text("detail.trailer.hint"))
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if watch != nil {
                SectionHeader("detail.watch")
            }
            if plexLink != nil || trailer != nil {
                // Côte à côte ; l'un sous l'autre s'ils ne tiennent pas en entier.
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 10) { buttons }
                    VStack(spacing: 10) { buttons }
                }
                .lineLimit(1)
            }
            if let watch {
                if watch.isEmpty {
                    Text("detail.watch.none").foregroundStyle(.secondary)
                } else {
                    WatchGroup(label: "detail.watch.subscription", platforms: watch.subscription)
                    WatchGroup(label: "detail.watch.free", platforms: watch.free)
                    WatchGroup(label: "detail.watch.rentOrBuy", platforms: watch.rentOrBuy)
                }
                Text("detail.watch.credit")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }
}

private struct WatchGroup: View {
    let label: LocalizedStringKey
    let platforms: [WatchPlatform]

    var body: some View {
        if !platforms.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                Text(label)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 12) {
                        ForEach(platforms) { platform in
                            PlatformBadge(platform: platform)
                        }
                    }
                    .padding(.horizontal, 20)
                }
                .scrollIndicators(.hidden)
                .padding(.horizontal, -20)
            }
        }
    }
}

private struct PlatformBadge: View {
    let platform: WatchPlatform

    var body: some View {
        VStack(spacing: 4) {
            RemoteImage(url: platform.logoURL, fallbackSymbol: "play.tv")
                .frame(width: 52, height: 52)
                .imageEdge(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .accessibilityHidden(true)
            // Deux lignes réservées : la rangée ne saute pas selon la longueur des noms.
            Text(verbatim: platform.name)
                .font(.caption)
                .multilineTextAlignment(.center)
                .lineLimit(2, reservesSpace: true)
        }
        .frame(width: 72)
        .accessibilityElement(children: .combine)
    }
}

private struct CastSection: View {
    let cast: [CastPerson]

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeader("detail.cast")
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(Array(cast.enumerated()), id: \.offset) { _, person in
                        CastCard(person: person)
                    }
                }
                .padding(.horizontal, 20)
            }
            .scrollIndicators(.hidden)
            .padding(.horizontal, -20)
        }
    }
}

private struct CastCard: View {
    let person: CastPerson

    var body: some View {
        VStack(spacing: 6) {
            RemoteImage(url: person.profileURL, fallbackSymbol: "person.fill")
                .frame(width: 76, height: 76)
                .imageEdge(Circle())
            // Nom puis rôle collés, place libre en bas : la rangée ne saute pas.
            ZStack(alignment: .top) {
                VStack(spacing: 2) {
                    Text(verbatim: " ").font(.caption.weight(.semibold))
                        .lineLimit(2, reservesSpace: true)
                    Text(verbatim: " ").font(.caption)
                        .lineLimit(2, reservesSpace: true)
                }
                .hidden()
                VStack(spacing: 2) {
                    Text(verbatim: person.name)
                        .font(.caption.weight(.semibold))
                        .lineLimit(2)
                        .multilineTextAlignment(.center)
                    if let character = person.character {
                        Text(verbatim: character)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(2)
                            .multilineTextAlignment(.center)
                    }
                }
            }
        }
        .frame(width: 88)
        .accessibilityElement(children: .combine)
    }
}

private struct SeasonsSection: View {
    let seasons: [SeasonEntry]
    /// Ouvre le choix des saisons ; `nil` tant que la série n'est pas à voir.
    let onEdit: (() -> Void)?
    let onSelect: (SeasonEntry) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                SectionHeader("detail.seasons.title")
                Spacer(minLength: 12)
                if let onEdit {
                    Button("watchlist.edit", action: onEdit)
                        .buttonStyle(.borderless)
                        .accessibilityLabel(Text("watchlist.editSeasons"))
                }
            }
            VStack(spacing: 10) {
                ForEach(seasons) { season in
                    Button { onSelect(season) } label: { SeasonRow(season: season) }
                        .buttonStyle(.plain)
                }
            }
        }
    }
}

private struct SeasonRow: View {
    let season: SeasonEntry

    var body: some View {
        HStack(spacing: 14) {
            RemoteImage(url: season.posterURL, fallbackSymbol: "tv")
                .frame(width: 48, height: 72)
                .imageEdge(ConcentricRectangle(corners: .concentric, isUniform: true))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: season.name).font(.headline)
                Text(verbatim: season.metaLine).font(.subheadline).foregroundStyle(.secondary)
            }
            Spacer(minLength: 8)
            Image(systemName: "chevron.right")
                .foregroundStyle(.secondary)
                .accessibilityHidden(true)
        }
        .padding(12)
        .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
        .background(HeyTheme.fill, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        // La vignette suit ce coin : rayon de la carte moins la marge.
        .containerShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
}

/// Rangée d'affiches de la fiche : la saga, les titres similaires.
private struct TitlesSection: View {
    let header: LocalizedStringKey
    let titles: [Title]
    let context: String
    let parent: TitleRef
    let zoom: Namespace.ID

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeader(header)
            PosterRow(titles: titles, context: "\(context).\(parent.kind).\(parent.id)", zoom: zoom)
                .padding(.horizontal, -20)
        }
    }
}

/// Fond de toute la fiche, comme Android (`AmbientArtwork`) : l'affiche très
/// floutée sous un voile du fond de l'app, qui teinte la page à ses couleurs.
/// Ce n'est pas du verre : une image floutée une fois, qui ne défile pas.
private struct AmbientArtwork: View {
    let url: URL?

    var body: some View {
        ZStack {
            HeyTheme.background
            if let url {
                Color.clear
                    .overlay { RemoteImage(url: url) }
                    .clipped()
                    .blur(radius: 72, opaque: true)
            }
            LinearGradient(
                stops: [
                    .init(color: HeyTheme.background.opacity(0.5), location: 0),
                    .init(color: HeyTheme.background.opacity(0.7), location: 0.5),
                    .init(color: HeyTheme.background.opacity(0.86), location: 1),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }
}
