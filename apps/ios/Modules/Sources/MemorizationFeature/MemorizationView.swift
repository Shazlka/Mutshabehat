import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

/// The memorization module, opened full-screen from the reader's top bar: a dashboard with detail screens
/// pushed on a navigation stack and one bottom button to update the memorization.
public struct MemorizationView: View {
    public let metadata: any QuranMetadataPort
    public let store: MemorizationStore
    public let cloudSync: (any CloudSyncPort)?
    public let backupDestination: (@MainActor () -> AnyView)?
    public let backupAvailable: Bool
    public let backupStatus: (@MainActor () -> MemorizationBackupStatus)?
    public let onRefreshBackupStatus: (@MainActor () -> Void)?
    /// Closes the module and shows this page (and ayah) in the Mushaf.
    public let onOpenInMushaf: (Int, AyahKey?) -> Void

    @Environment(\.dismiss) private var dismiss
    @AppStorage(AppLanguage.storageKey) private var languageRaw = AppLanguage.defaultCode
    @State private var path: [MemorizationRoute] = []
    @State private var updateRequest: UpdateRequest?
    @State private var reviewRequest: ReviewRequest?
    @State private var toast: ToastState?

    private var language: AppLanguage { AppLanguage(rawValue: languageRaw) ?? .deviceDefault }

    public struct UpdateRequest: Identifiable, Sendable {
        public let id = UUID()
        public var selection: MemorizationSelection?

        public init(selection: MemorizationSelection? = nil) {
            self.selection = selection
        }
    }

    public init(
        metadata: any QuranMetadataPort,
        store: MemorizationStore,
        cloudSync: (any CloudSyncPort)? = nil,
        backupDestination: (@MainActor () -> AnyView)? = nil,
        backupAvailable: Bool = false,
        backupStatus: (@MainActor () -> MemorizationBackupStatus)? = nil,
        onRefreshBackupStatus: (@MainActor () -> Void)? = nil,
        onOpenInMushaf: @escaping (Int, AyahKey?) -> Void
    ) {
        self.metadata = metadata
        self.store = store
        self.cloudSync = cloudSync
        self.backupDestination = backupDestination
        self.backupAvailable = backupAvailable
        self.backupStatus = backupStatus
        self.onRefreshBackupStatus = onRefreshBackupStatus
        self.onOpenInMushaf = onOpenInMushaf
    }

    public var body: some View {
        NavigationStack(path: $path) {
            DashboardView(
                metadata: metadata,
                store: store,
                language: language,
                backupAvailable: backupAvailable,
                backupStatus: backupStatus,
                onRefreshBackupStatus: onRefreshBackupStatus,
                navigate: { path.append($0) },
                update: { updateRequest = UpdateRequest(selection: $0) },
                openInMushaf: openInMushaf,
                startReview: { reviewRequest = ReviewRequest(selection: $0, title: $1) }
            )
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
                if let cloudSync, cloudSync.isSignedIn {
                    await cloudSync.syncNow(dataset: .memorization)
                }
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
            .memorizationToast(
                $toast,
                store: store,
                metadata: metadata,
                language: language,
                undoFailed: { path.append(.history) }   // the history screen explains and offers "undo anyway"
            )
        }
        .environment(\.layoutDirection, language.layoutDirection)
        .sheet(item: $reviewRequest) { request in
            ReviewView(selection: request.selection, title: request.title, metadata: metadata, store: store, language: language) { result, plan in
                showToast(result: result, plan: plan)
            }
        }
        .sheet(item: $updateRequest) { request in
            UpdateSheet(store: store, metadata: metadata, language: language, initial: request.selection) { result, plan in
                showToast(result: result, plan: plan)
            }
        }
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
            SurahListView(
                metadata: metadata,
                store: store,
                language: language,
                openSurah: { path.append(.surahDetail($0)) }
            )
        case .surahDetail(let number):
            SurahDetailView(
                surah: number,
                metadata: metadata,
                store: store,
                language: language,
                openInMushaf: openInMushaf,
                update: { updateRequest = UpdateRequest(selection: $0) }
            )
        case .pageGrid:
            PageGridView(store: store, language: language, openPage: { openInMushaf($0, nil) }, longPressPage: { _ in })
        case let .ayahList(filter):
            AyahStatusListView(
                initialFilter: filter,
                metadata: metadata,
                store: store,
                language: language,
                openAyah: { openInMushaf($0, $1) }
            )
        case .history:
            HistoryView(metadata: metadata, store: store, language: language)
        case .backup:
            if let backupDestination {
                backupDestination()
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
