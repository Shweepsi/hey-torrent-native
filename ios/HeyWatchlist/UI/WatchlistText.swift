import SwiftUI

// Textes de la watchlist, construits à partir des clés de Localizable.xcstrings.

extension WatchlistEntry {
    /// Nom court de l'état de la demande ; `nil` sans demande ni envoi en attente (compte libre).
    var stateText: Text? {
        if pending { return Text("watchlist.state.pending") }
        switch state {
        case nil: return nil
        case .requested: return Text("watchlist.state.requested")
        case .inProgress: return Text("watchlist.state.inProgress")
        case .available: return Text("watchlist.state.available")
        case .refused:
            if let refusalReason { return Text("watchlist.state.refused.reason \(refusalReason)") }
            return Text("watchlist.state.refused")
        }
    }

    /// Teinte de l'état, comme Android : un repère en plus du texte et de
    /// l'icône, jamais seule.
    var stateColor: Color {
        if pending { return .secondary }
        switch state {
        case nil: return .secondary
        case .requested: return HeyTheme.primary
        case .inProgress: return HeyTheme.warning
        case .available: return HeyTheme.success
        case .refused: return HeyTheme.error
        }
    }

    /// Demande qui attend encore (demandée ou en cours) : « Vu » la retirerait,
    /// d'où une confirmation avant de le marquer.
    var requestPending: Bool { state == .requested || state == .inProgress }

    /// Icône de l'état, comme Android.
    var stateSymbol: String {
        if pending { return "clock" }
        switch state {
        case nil: return "checkmark"
        case .requested: return "clock"
        case .inProgress: return "arrow.down"
        case .available: return "play.fill"
        case .refused: return "xmark"
        }
    }

    /// « Saison 2 », « Saisons 1, 3 et épisodes spéciaux » ; `nil` pour un film,
    /// ou une série pas encore figée par le serveur.
    var seasonsText: Text? {
        guard ref.kind == .series else { return nil }
        guard let seasons else { return nil }
        let numbered = seasons.filter { $0 > 0 }
        let list = numbered.map(String.init).joined(separator: ", ")
        if numbered.isEmpty { return Text("watchlist.specials") }
        // Une seule saison ou plusieurs : deux textes, sans règle de pluriel à deux nombres.
        switch (numbered.count == 1, seasons.contains(0)) {
        case (true, false): return Text("watchlist.season.one \(list)")
        case (false, false): return Text("watchlist.seasons.many \(list)")
        case (true, true): return Text("watchlist.season.one.specials \(list)")
        case (false, true): return Text("watchlist.seasons.many.specials \(list)")
        }
    }
}

/// Pastille de l'état d'une demande (comme `StatePill` d'Android) : icône,
/// texte et teinte. Fond uni, pas de verre : elle se répète dans une liste.
/// Rien pour une entrée sans demande (compte libre).
struct StatePill: View {
    let entry: WatchlistEntry

    var body: some View {
        if let text = entry.stateText {
            StateBadge(text: text, symbol: entry.stateSymbol, tint: entry.stateColor)
        }
    }
}

/// État du titre sous son nom, sur la fiche (comme `DetailStatePill` d’Android) :
/// l'envoi en attente ou l'état de la demande, sinon « Vu le … », sinon « Sur
/// Plex ». Rien pour un titre simplement dans la watchlist d'un compte libre :
/// la bascule allumée le dit déjà.
struct DetailStatePill: View {
    let entry: WatchlistEntry?
    let onPlex: Bool

    var body: some View {
        if let entry, entry.stateText != nil {
            StatePill(entry: entry)
        } else if let watchedAt = entry?.watchedAt {
            StateBadge(text: Text("watchlist.watchedOn \(Formatting.day(watchedAt))"), symbol: "eye.fill", tint: HeyTheme.success)
        } else if onPlex {
            StateBadge(text: Text("badge.onPlex"), symbol: "play.fill", tint: HeyTheme.success)
        }
    }
}

/// Pastille : icône, texte et teinte, sur fond teinté uni.
struct StateBadge: View {
    let text: Text
    let symbol: String
    let tint: Color

    var body: some View {
        Label {
            text.lineLimit(2)
        } icon: {
            Image(systemName: symbol).font(.caption.weight(.bold))
        }
        .labelStyle(StatePillLabelStyle())
        .font(.caption.weight(.semibold))
        .foregroundStyle(tint)
        .padding(.horizontal, 10)
        .padding(.vertical, 5)
        .background(tint.opacity(0.14), in: Capsule())
        .overlay { Capsule().strokeBorder(tint.opacity(0.35), lineWidth: 1) }
    }
}

private struct StatePillLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 6) {
            configuration.icon
            configuration.title
        }
    }
}
