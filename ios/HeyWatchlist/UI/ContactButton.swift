import SwiftUI

/// Bouton qui ouvre l'app d'e-mail vers l'adresse de contact donnée par le
/// serveur, avec l'objet déjà rempli. Rien n'est envoyé sans la personne ;
/// sans app d'e-mail, une courte alerte le dit.
struct ContactButton<Content: View>: View {
    let email: String
    let subject: String
    @ViewBuilder let label: Content

    @Environment(\.openURL) private var openURL
    @State private var unavailable = false

    var body: some View {
        Button {
            guard let url = mailto else {
                unavailable = true
                return
            }
            openURL(url) { accepted in
                if !accepted { unavailable = true }
            }
        } label: {
            label
        }
        .alert("contact.unavailable", isPresented: $unavailable) {}
    }

    private var mailto: URL? {
        var components = URLComponents()
        components.scheme = "mailto"
        components.path = email
        components.queryItems = [URLQueryItem(name: "subject", value: subject)]
        return components.url
    }
}
