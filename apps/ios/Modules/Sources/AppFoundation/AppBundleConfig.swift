import Foundation

/// Injected bundle URLs and app metadata so feature modules never hardcode `Bundle.main` resource lookups.
public struct AppBundleConfig: @unchecked Sendable {
    public let mushafDBURL: URL?
    public let mutshabehatSeedDBURL: URL?
    public let qiraatBundleURL: URL?
    public let qiraatReferencesURL: URL?
    public let mutoonBundleURL: URL?
    public let fontsDirectoryURL: URL?
    public let appVersion: String
    public let resourcesBundle: Bundle
    public let loginLogoURL: URL?

    public init(
        mushafDBURL: URL? = nil,
        mutshabehatSeedDBURL: URL? = nil,
        qiraatBundleURL: URL? = nil,
        qiraatReferencesURL: URL? = nil,
        mutoonBundleURL: URL? = nil,
        fontsDirectoryURL: URL? = nil,
        appVersion: String = "0",
        resourcesBundle: Bundle = .main,
        loginLogoURL: URL? = nil
    ) {
        self.mushafDBURL = mushafDBURL
        self.mutshabehatSeedDBURL = mutshabehatSeedDBURL
        self.qiraatBundleURL = qiraatBundleURL
        self.qiraatReferencesURL = qiraatReferencesURL
        self.mutoonBundleURL = mutoonBundleURL
        self.fontsDirectoryURL = fontsDirectoryURL
        self.appVersion = appVersion
        self.resourcesBundle = resourcesBundle
        self.loginLogoURL = loginLogoURL
    }

    public static func fromBundle(_ bundle: Bundle = .main) -> AppBundleConfig {
        let shortVersion = bundle.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
        return AppBundleConfig(
            mushafDBURL: bundle.url(forResource: "mushaf", withExtension: "sqlite"),
            mutshabehatSeedDBURL: bundle.url(forResource: "mutshabehat", withExtension: "sqlite"),
            qiraatBundleURL: bundle.url(forResource: "Qiraat", withExtension: nil),
            qiraatReferencesURL: bundle.url(forResource: "QiraatReferences", withExtension: nil),
            mutoonBundleURL: bundle.url(forResource: "QiraatMutoon", withExtension: nil),
            fontsDirectoryURL: bundle.url(forResource: "Fonts", withExtension: nil),
            appVersion: shortVersion,
            resourcesBundle: bundle,
            loginLogoURL: bundle.url(forResource: "QiraatLoginLogo", withExtension: "png")
        )
    }
}
