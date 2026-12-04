import MushafCore
import SwiftUI

/// Where the module can navigate to from the dashboard.
enum MemorizationRoute: Hashable {
    case surahList
    case surahDetail(Int)
    case pageGrid
    case ayahList(AyahFilter)
    case history
    case backup
}

enum AyahFilter: Hashable {
    case status(MemorizationStatus)
    case dueForReview
    case currentlyLearning
}

/// The memorization module, opened full-screen from the reader's top bar: a dashboard with detail screens
/// pushed on a navigation stack and one bottom button to update the memorization.
struct MemorizationView: View {
    let library: MushafLibrary
    let store: MemorizationStore
    /// Closes the module and shows this page (and ayah) in the Mushaf.
    let onOpenInMushaf: (Int, AyahKey?) -> Void

    @Environment(\.dismiss) private var dismiss
    @AppStorage(AppLanguage.storageKey) private var languageRaw = AppLanguage.defaultCode
    @State private var path: [MemorizationRoute] = []
    @State private var updateRequest: UpdateRequest?
    @State private var reviewRequest: ReviewRequest?
    @State private var toast: ToastState?

    private var language: AppLanguage { AppLanguage(rawValue: languageRaw) ?? .deviceDefault }

    struct UpdateRequest: Identifiable {
        let id = UUID()
        var selection: MemorizationSelection?
    }

    var body: some View {
        NavigationStack(path: $path) {
            DashboardView(library: library, store: store, language: language,
                          navigate: { route in if case .backup = route { PerfSignpost.event("tap.backup") }; path.append(route) },
                          update: { updateRequest = UpdateRequest(selection: $0) },
                          openInMushaf: openInMushaf,
                          startReview: { reviewRequest = ReviewRequest(selection: $0, title: $1) })
                .navigationTitle(language == .arabic ? "الحفظ" : "Memorization")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(language == .arabic ? "إغلاق" : "Close") { dismiss() }
                            .accessibilityIdentifier("memo-close")
                    }
                }
                .navigationDestination(for: MemorizationRoute.self) { route in
                    destination(route)
                }
                .task {
                    await library.cloudAccount?.syncOnScreenAppear(library: library, dataset: .memorization)
                }
                .softBottomScrollEdge()
                .overlay {
                    if let problem = store.storageProblem {
                        ContentUnavailableView {
                            Label(language == .arabic ? "تعذّر فتح بيانات الحفظ" : "Couldn’t open the memorization data",
                                  systemImage: "exclamationmark.triangle")
                        } description: {
                            Text(language == .arabic
                                 ? "لن تُحفظ أي تغييرات حتى تُحل المشكلة. أعد تشغيل التطبيق، وإن استمرت فاستعد نسخة احتياطية من الإعدادات."
                                 : "No changes will be saved until this is fixed. Restart the app, and if it persists restore a backup from Settings.")
                            Text(verbatim: problem).font(.footnote).foregroundStyle(.secondary)
                        }
                        .background(Color(.systemBackground))
                        .accessibilityIdentifier("memo-storage-problem")
                    }
                }
                .safeAreaInset(edge: .bottom) { updateButton }
                .memorizationToast($toast, store: store, library: library, language: language,
                                   undoFailed: { path.append(.history) })   // the history screen explains and offers "undo anyway"
        }
        .environment(\.layoutDirection, language.layoutDirection)
        .sheet(item: $reviewRequest) { request in
            ReviewView(selection: request.selection, title: request.title, store: store, language: language) { result, plan in
                showToast(result: result, plan: plan)
            }
        }
        .sheet(item: $updateRequest) { request in
            UpdateSheet(store: store, library: library, language: language, initial: request.selection) { result, plan in
                showToast(result: result, plan: plan)
            }
        }
        .onAppear { PerfSignpost.event("screen.memorization") }
    }

    // MARK: Pieces

    private var updateButton: some View {
        Button {
            updateRequest = UpdateRequest(selection: nil)
        } label: {
            Text(language == .arabic ? "تحديث الحفظ" : "Update memorization")
                .font(.headline)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 14)
        }
        .primaryActionStyle()
        .tint(MemorizationTheme.color(.mastered))
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .bottomBarSurface()
        .accessibilityIdentifier("memo-update-button")
    }

    @ViewBuilder
    private func destination(_ route: MemorizationRoute) -> some View {
        switch route {
        case .surahList:
            SurahListView(library: library, store: store, language: language,
                          openSurah: { path.append(.surahDetail($0)) })
        case .surahDetail(let number):
            SurahDetailView(surah: number, library: library, store: store, language: language,
                            openInMushaf: openInMushaf,
                            update: { updateRequest = UpdateRequest(selection: $0) })
        case .pageGrid: PageGridView(store: store, language: language, openPage: { openInMushaf($0, nil) }, longPressPage: { _ in })
        case let .ayahList(filter): AyahStatusListView(initialFilter: filter, library: library, store: store, language: language, openAyah: { openInMushaf($0, $1) })
        case .history: HistoryView(library: library, store: store, language: language)
        case .backup:
            if let controller = library.backupController {
                BackupSettingsView(controller: controller, language: language)
            }
        }
    }

    private func openInMushaf(_ page: Int, _ ayah: AyahKey?) {
        dismiss()
        onOpenInMushaf(page, ayah)
    }

    private func showToast(result: MemorizationStore.ApplyResult, plan: BatchPlan) {
        toast = ToastState(result: result, plan: plan)
    }
}

