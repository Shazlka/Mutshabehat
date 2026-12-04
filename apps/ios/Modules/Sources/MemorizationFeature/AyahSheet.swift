import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

public struct AyahSheetTarget: Identifiable, Sendable {
    public let page: MushafPage
    public let ayah: AyahKey
    public var id: String { ayah.description }

    public init(page: MushafPage, ayah: AyahKey) {
        self.page = page
        self.ayah = ayah
    }
}

/// What a long-press on an ayah offers: the two bookmark actions, the ayah's memorization status,
/// the "currently learning" flag, the whole page, and the start of a range of ayat.
public struct AyahSheet: View {
    public let target: AyahSheetTarget
    public let metadata: any QuranMetadataPort
    public let store: MemorizationStore
    public let language: AppLanguage
    public let isAyahBookmarked: Bool
    public let isPageBookmarked: Bool
    public let toggleAyahBookmark: () -> Void
    public let togglePageBookmark: () -> Void
    public let startRange: () -> Void
    public let openPageSheet: () -> Void
    public let onApplied: (MemorizationStore.ApplyResult, BatchPlan) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var errorMessage: String?

    public init(
        target: AyahSheetTarget,
        metadata: any QuranMetadataPort,
        store: MemorizationStore,
        language: AppLanguage,
        isAyahBookmarked: Bool,
        isPageBookmarked: Bool,
        toggleAyahBookmark: @escaping () -> Void,
        togglePageBookmark: @escaping () -> Void,
        startRange: @escaping () -> Void,
        openPageSheet: @escaping () -> Void,
        onApplied: @escaping (MemorizationStore.ApplyResult, BatchPlan) -> Void
    ) {
        self.target = target
        self.metadata = metadata
        self.store = store
        self.language = language
        self.isAyahBookmarked = isAyahBookmarked
        self.isPageBookmarked = isPageBookmarked
        self.toggleAyahBookmark = toggleAyahBookmark
        self.togglePageBookmark = togglePageBookmark
        self.startRange = startRange
        self.openPageSheet = openPageSheet
        self.onApplied = onApplied
    }

    private var key: AyahKey { target.ayah }
    private var current: AyahMemorizationRecord? { store.record(of: key) }
    private var surahName: String { metadata.surahNames[key.surah] ?? "\(key.surah)" }

    public var body: some View {
        NavigationStack {
            List {
                Section {
                    Text(verbatim: copy("\(surahName) - آية \(MemorizationTheme.number(key.ayah, language: language)) (صفحة \(MemorizationTheme.number(target.page.number, language: language)))",
                                        "\(surahName) - Ayah \(key.ayah) (Page \(target.page.number))"))
                        .font(.subheadline)
                }

                Section(copy("الفواصل", "Bookmarks")) {
                    Button(isAyahBookmarked ? copy("إزالة فاصل الآية", "Remove Ayah Bookmark") : copy("حفظ فاصل للآية", "Bookmark Ayah")) {
                        toggleAyahBookmark()
                        dismiss()
                    }
                    .accessibilityIdentifier("ayah-sheet-bookmark-ayah")
                    Button(isPageBookmarked ? copy("إزالة فاصل الصفحة", "Remove Page Bookmark") : copy("حفظ فاصل للصفحة", "Bookmark Page")) {
                        togglePageBookmark()
                        dismiss()
                    }
                    .accessibilityIdentifier("ayah-sheet-bookmark-page")
                }

                Section(copy("حالة الحفظ", "Memorization status")) {
                    ForEach(MemorizationStatus.allCases, id: \.self) { status in
                        Button { apply(status) } label: {
                            HStack {
                                Text(verbatim: MemorizationTheme.shape(status))
                                    .frame(width: 30)
                                    .foregroundStyle(MemorizationTheme.color(status))
                                Text(verbatim: MemorizationTheme.label(status, language: language))
                                Spacer()
                                if store.status(of: key) == status {
                                    Image(systemName: "checkmark").foregroundStyle(MemorizationTheme.color(status))
                                }
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("memo-ayah-status-\(status.rawValue)")
                    }
                    Toggle(copy("قيد الحفظ", "Currently memorizing"), isOn: Binding(
                        get: { current?.isCurrentlyLearning ?? false },
                        set: { setLearning($0) }))
                        .tint(.switchOn)
                        .accessibilityIdentifier("memo-ayah-learning")
                }

                Section {
                    Button(copy("تحديد من هنا", "Start a range here")) {
                        startRange()
                        dismiss()
                    }
                    .accessibilityIdentifier("memo-range-start")
                    Button(copy("تحديث حفظ الصفحة كلها", "Update the whole page")) {
                        dismiss()
                        openPageSheet()
                    }
                    .accessibilityIdentifier("memo-ayah-page-all")
                }
            }
            .navigationTitle(copy("خيارات الآية", "Ayah options"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(copy("إغلاق", "Close")) { dismiss() } } }
            .updateFailureAlert(language: language, message: $errorMessage)
        }
        .environment(\.layoutDirection, language.layoutDirection)
        .presentationDetents([.large])
        .presentationSizing(.page)
    }

    private func apply(_ status: MemorizationStatus) {
        let plan = store.plan(.ayahRange(surah: key.surah, from: key.ayah, to: key.ayah), label: "\(surahName) \(key.ayah)",
                              status: status)
        guard !plan.changes.isEmpty else { dismiss(); return }
        do {
            let result = try store.apply(plan)
            onApplied(result, plan)
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func setLearning(_ value: Bool) {
        let status = store.status(of: key)
        let plan = store.plan(.ayahRange(surah: key.surah, from: key.ayah, to: key.ayah), label: "\(surahName) \(key.ayah)",
                              status: status, learning: value)
        guard !plan.changes.isEmpty else { return }
        do {
            let result = try store.apply(plan)
            onApplied(result, plan)
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func copy(_ ar: String, _ en: String) -> String { language == .arabic ? ar : en }
}

/// Shown at the bottom of the reader while the start of a range is stored: «من البقرة ١٢ — اختر آية النهاية».
public struct RangePill: View {
    public let start: AyahKey
    public let surahNames: [Int: String]
    public let language: AppLanguage
    public let cancel: () -> Void

    public init(start: AyahKey, surahNames: [Int: String], language: AppLanguage, cancel: @escaping () -> Void) {
        self.start = start
        self.surahNames = surahNames
        self.language = language
        self.cancel = cancel
    }

    public init(start: AyahKey, metadata: any QuranMetadataPort, language: AppLanguage, cancel: @escaping () -> Void) {
        self.init(start: start, surahNames: metadata.surahNames, language: language, cancel: cancel)
    }

    public var body: some View {
        HStack(spacing: 12) {
            let name = surahNames[start.surah] ?? "\(start.surah)"
            Text(verbatim: language == .arabic
                 ? "من \(name) \(MemorizationTheme.number(start.ayah, language: language)) — اختر آية النهاية"
                 : "From \(name) \(start.ayah) — choose the last ayah")
                .font(.subheadline.weight(.semibold))
                .accessibilityIdentifier("memo-range-pill")
            Button(language == .arabic ? "إلغاء" : "Cancel", action: cancel)
                .font(.subheadline.weight(.bold))
                .accessibilityIdentifier("memo-range-cancel")
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .floatingSurface(Capsule())
        .environment(\.layoutDirection, language.layoutDirection)
    }
}

public struct RangeRequest: Identifiable, Sendable {
    public let id = UUID()
    public let selection: MemorizationSelection

    public init(selection: MemorizationSelection) {
        self.selection = selection
    }
}
