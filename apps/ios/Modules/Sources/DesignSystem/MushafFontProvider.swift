import CoreText
import Foundation
import os
import SwiftUI
import UIKit

public enum MushafFontProvider: Sendable {
    public static let fontName = "KFGQPCUthmanicScriptHAFS"
    private static let fontFileName = "KFGQPC Uthmanic Script HAFS Regular"

    private static let didRegisterLock = OSAllocatedUnfairLock(initialState: false)

    public static func registerHafsFontIfNeeded(fontsURL: URL? = nil, bundle: Bundle = .main) {
        let alreadyRegistered = didRegisterLock.withLock { $0 }
        guard !alreadyRegistered else { return }

        if UIFont(name: fontName, size: 17) != nil {
            didRegisterLock.withLock { $0 = true }
            return
        }

        let candidateURLs: [URL] = [
            fontsURL?.appendingPathComponent("\(fontFileName).otf"),
            bundle.url(forResource: fontFileName, withExtension: "otf", subdirectory: "Fonts"),
            bundle.url(forResource: fontFileName, withExtension: "otf"),
            Bundle.main.url(forResource: fontFileName, withExtension: "otf", subdirectory: "Fonts"),
            Bundle.main.url(forResource: fontFileName, withExtension: "otf"),
        ].compactMap { $0 }

        for url in candidateURLs where FileManager.default.fileExists(atPath: url.path) {
            var error: Unmanaged<CFError>?
            if CTFontManagerRegisterFontsForURL(url as CFURL, .process, &error) || error == nil {
                didRegisterLock.withLock { $0 = true }
                break
            }
        }
    }

    public static func uiFont(size: CGFloat) -> UIFont {
        if let font = UIFont(name: fontName, size: size) {
            return font
        }
        registerHafsFontIfNeeded()
        if let font = UIFont(name: fontName, size: size) {
            return font
        }
        return UIFont.systemFont(ofSize: size, weight: .regular)
    }

    public static func swiftUIFont(size: CGFloat, relativeTo style: Font.TextStyle = .body) -> Font {
        registerHafsFontIfNeeded()
        return .custom(fontName, size: size, relativeTo: style)
    }
}
