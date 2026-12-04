import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

/// The page's memorization state in the reader's top banner: its shape, a short word, and a hairline bar of
/// the ayah mix. Colour repeats what the shape and word already say.
public struct PageStatusMark: View {
    public let page: Int
    public let progress: MemorizationPageProgress
    public var showsPageNumber: Bool
    /// How much the mark shows: everything; the shape over the short word (no ayah-mix bar) where the header is
    /// narrow; or the shape and bar alone where even that does not fit. VoiceOver reads the full summary in every form.
    public enum Form: Sendable { case full, labeled, minimal }
    public var form: Form
    public let language: AppLanguage
    /// In the side rail the short word may take two lines.
    public var wrapsWord: Bool

    public init(
        page: Int,
        progress: MemorizationPageProgress,
        showsPageNumber: Bool = false,
        form: Form = .full,
        language: AppLanguage,
        wrapsWord: Bool = false
    ) {
        self.page = page
        self.progress = progress
        self.showsPageNumber = showsPageNumber
        self.form = form
        self.language = language
        self.wrapsWord = wrapsWord
    }

    public var body: some View {
        let status = progress.state
        let color = MemorizationTheme.color(status)
        Group {
            switch form {
            case .labeled:
                VStack(spacing: 0) {
                    HStack(spacing: 4) {
                        Text(verbatim: MemorizationTheme.shape(status)).font(.subheadline.weight(.bold))
                        if showsPageNumber {
                            Text(verbatim: MemorizationTheme.number(page, language: language))
                                .font(.caption2.monospacedDigit())
                                .opacity(0.8)
                        }
                    }
                    Text(verbatim: MemorizationTheme.shortLabel(status, language: language))
                        .font(.caption2.weight(.semibold))
                        .lineLimit(wrapsWord ? 2 : 1)
                        .minimumScaleFactor(wrapsWord ? 0.7 : 1)
                        .allowsTightening(wrapsWord)
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: !wrapsWord, vertical: true)
                }
            case .minimal:
                VStack(spacing: 2) {
                    HStack(spacing: 4) {
                        Text(verbatim: MemorizationTheme.shape(status)).font(.subheadline.weight(.bold))
                        if showsPageNumber {
                            Text(verbatim: MemorizationTheme.number(page, language: language))
                                .font(.caption2.monospacedDigit())
                                .opacity(0.8)
                        }
                    }
                    MemorizationMixBar(fractions: progress.mix.fractions)
                        .frame(width: 36)
                }
            case .full:
                VStack(spacing: 2) {
                    HStack(spacing: 4) {
                        Text(verbatim: MemorizationTheme.shape(status)).font(.subheadline.weight(.bold))
                        Text(verbatim: MemorizationTheme.shortLabel(status, language: language))
                            .font(.caption.weight(.semibold))
                            .lineLimit(1)
                        if showsPageNumber {
                            Text(verbatim: MemorizationTheme.number(page, language: language))
                                .font(.caption2.monospacedDigit())
                                .opacity(0.8)
                        }
                    }
                    MemorizationMixBar(fractions: progress.mix.fractions)
                        .frame(width: 64)
                }
            }
        }
        .foregroundStyle(color)
        // The side rail is 80 pt wide: a narrower inset there lets «Not memorized» fit on two lines.
        .padding(.horizontal, wrapsWord ? 5 : 10)
        .padding(.vertical, 5)
        // A tall two-line mark in the side rail gets square-ish corners: a capsule's round ends would crowd the word.
        .background(RoundedRectangle(cornerRadius: wrapsWord ? 12 : 22, style: .continuous).fill(color.opacity(0.12)))
        .overlay(RoundedRectangle(cornerRadius: wrapsWord ? 12 : 22, style: .continuous)
            .strokeBorder(color.opacity(0.55), lineWidth: 1))
        // The capsule keeps its size; the button around it is at least 44 pt tall.
        .frame(minHeight: 44)
        .contentShape(Rectangle())
        .environment(\.layoutDirection, language.layoutDirection)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(MemorizationTheme.pageSummary(page: page, progress: progress, language: language))
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("memo-banner-mark-\(page)")
    }
}
