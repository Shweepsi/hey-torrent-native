import SwiftUI

/// Compte connecté mais pas encore accepté (ou refusé) : rien d'autre de l'app
/// n'est accessible. L'accès est relu à chaque retour dans l'app et quand une
/// notification annonce l'acceptation.
struct WaitingView: View {
    let model: AccountModel
    let state: AccountModel.SignedIn
    @State private var confirmingDeletion = false
    @Environment(\.scenePhase) private var scenePhase

    private var refused: Bool { state.profile.access == .refused }

    var body: some View {
        GeometryReader { proxy in
            ScrollView {
                GlassEffectContainer(spacing: 12) {
                    VStack(alignment: .leading, spacing: 16) {
                        StatusOrb(refused: refused)
                        Text("app.name")
                            .font(.headline)
                            .foregroundStyle(.secondary)
                            .accessibilityAddTraits(.isHeader)
                        VStack(alignment: .leading, spacing: 16) {
                            title
                                .font(.title3.weight(.semibold))
                            Text(refused ? LocalizedStringKey("waiting.refusedBody") : "waiting.body")
                                .foregroundStyle(.secondary)
                            if !refused {
                                VStack(alignment: .leading, spacing: 12) {
                                    StepRow(text: "waiting.step.account", step: .done)
                                    StepRow(text: "waiting.step.review", step: .current)
                                    StepRow(text: "waiting.step.access", step: .next)
                                }
                                Button {
                                    Task { await model.checkAccess() }
                                } label: {
                                    Text(state.checking ? LocalizedStringKey("waiting.checking") : "waiting.check")
                                        .frame(maxWidth: .infinity, minHeight: 34)
                                }
                                .buttonStyle(.glassProminent)
                                .disabled(state.checking || state.busy)
                            }
                            if let failure = state.failure {
                                Text(failure.message)
                                    .foregroundStyle(HeyTheme.error)
                            }
                        }
                        .padding(24)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .glassEffect(.regular, in: .rect(cornerRadius: 28))

                        Button {
                            Task { await model.signOut() }
                        } label: {
                            Text("settings.signOut").frame(maxWidth: .infinity, minHeight: 34)
                        }
                        .buttonStyle(.glass)
                        .disabled(state.busy)
                        Button(role: .destructive) {
                            confirmingDeletion = true
                        } label: {
                            Text(refused ? LocalizedStringKey("settings.delete") : "waiting.withdraw")
                                .frame(maxWidth: .infinity, minHeight: 34)
                        }
                        .buttonStyle(.glass)
                        .disabled(state.busy)
                    }
                }
                .padding(24)
                // Posé en bas, à portée du pouce : le mur d'affiches reste visible au-dessus.
                .frame(maxWidth: .infinity, minHeight: proxy.size.height, alignment: .bottom)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .background { PosterWall(posters: model.welcomePosters) }
        .task { await model.loadWelcomePosters() }
        .sheet(isPresented: $confirmingDeletion) {
            DeleteAccountSheet(model: model, state: state, isPresented: $confirmingDeletion)
                .presentationDetents([.medium])
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { await model.checkAccess() } }
        }
        .onReceive(NotificationCenter.default.publisher(for: PushCenter.accessGranted)) { _ in
            Task { await model.checkAccess() }
        }
    }

    @ViewBuilder
    private var title: some View {
        if refused {
            Text("waiting.refusedTitle")
        } else if let name = state.profile.firstName {
            Text("waiting.titleNamed \(name)")
        } else {
            Text("waiting.title")
        }
    }
}

/// Pastille d'état en haut de l'attente (comme Android) : une horloge entourée
/// d'un halo qui respire, ou une croix pour un accès refusé, sans mouvement.
private struct StatusOrb: View {
    let refused: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var halo: CGFloat = 0.5

    private var tint: Color { refused ? HeyTheme.error : HeyTheme.primary }
    private var breathing: Bool { !refused && !reduceMotion }

    var body: some View {
        ZStack {
            Circle()
                .fill(tint.opacity(0.10 + 0.14 * halo))
                .scaleEffect(0.86 + 0.14 * halo)
            Image(systemName: refused ? "xmark" : "clock")
                .font(.system(size: 28, weight: .semibold))
                .foregroundStyle(tint)
                .frame(width: 64, height: 64)
                .glassEffect(.regular, in: .circle)
        }
        .frame(width: 88, height: 88)
        .accessibilityHidden(true)
        .task(id: breathing) {
            var still = Transaction()
            still.disablesAnimations = true
            withTransaction(still) { halo = breathing ? 0 : 0.5 }
            guard breathing else { return }
            await Task.yield()
            withAnimation(.easeInOut(duration: 1.8).repeatForever(autoreverses: true)) { halo = 1 }
        }
    }
}

/// Une étape du parcours d'accès, avec son état écrit (pas seulement en couleur).
private struct StepRow: View {
    enum Step { case done, current, next }

    let text: LocalizedStringKey
    let step: Step

    private var tint: Color {
        switch step {
        case .done: HeyTheme.success
        case .current: HeyTheme.primary
        case .next: .secondary
        }
    }

    private var stateText: LocalizedStringKey {
        switch step {
        case .done: "waiting.step.done"
        case .current: "waiting.step.current"
        case .next: "waiting.step.next"
        }
    }

    private var symbol: String? {
        switch step {
        case .done: "checkmark"
        case .current: "clock"
        case .next: nil
        }
    }

    var body: some View {
        HStack(spacing: 14) {
            ZStack {
                Circle().fill(tint.opacity(0.16))
                Circle().strokeBorder(tint.opacity(0.45), lineWidth: 1)
                if let symbol {
                    Image(systemName: symbol)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(tint)
                }
            }
            .frame(width: 28, height: 28)
            .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(text)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(step == .next ? .secondary : .primary)
                Text(stateText)
                    .font(.caption)
                    .foregroundStyle(tint)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
    }
}
