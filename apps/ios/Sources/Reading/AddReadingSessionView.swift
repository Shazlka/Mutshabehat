import MushafCore
import SwiftUI

struct AddReadingSessionView: View {
    let library: MushafLibrary
    let initialDate: Date?
    let onStageAddition: ((PendingDayReadingAddition) -> Void)?
    let onSave: () -> Void

    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var tracker: ReadingTracker

    init(
        library: MushafLibrary,
        initialDate: Date? = nil,
        onStageAddition: ((PendingDayReadingAddition) -> Void)? = nil,
        onSave: @escaping () -> Void = {}
    ) {
        self.library = library
        self.initialDate = initialDate
        self.onStageAddition = onStageAddition
        self.onSave = onSave
        _tracker = ObservedObject(wrappedValue: library.readingTracker)
        _sessionDate = State(initialValue: initialDate ?? Date())
    }

    enum RangeMode: String, CaseIterable, Identifiable {
        case bySurah = "bySurah"
        case byAyah = "byAyah"
        case byPage = "byPage"

        var title: String {
            switch self {
            case .bySurah: "سورة كاملة"
            case .byAyah: "حسب الآيات"
            case .byPage: "حسب الصفحات"
            }
        }

        var id: String { rawValue }
    }

    @State private var mode: RangeMode = .bySurah

    // Surah mode state
    @State private var selectedSurahNumber: Int = 1

    // Ayah mode state
    @State private var fromSurahNumber: Int = 1
    @State private var fromAyahNumber: Int = 1
    @State private var toSurahNumber: Int = 1
    @State private var toAyahNumber: Int = 7

    // Page mode state
    @State private var fromPage: Int = 1
    @State private var toPage: Int = 1

    // Metadata
    @State private var sessionDate: Date
    @State private var durationMinutes: Int = 15
    @State private var isFromMemory: Bool = false

    /// Shown under the save button when a session recorded nothing (an empty range, or a failed write).
    @State private var saveError: String?
    /// True while a session is being written; the write runs off the main thread, so the screen stays responsive.
    @State private var isSaving = false

    private let quickDurations = [5, 10, 15, 20, 30, 45, 60]

    /// The ayah range ends before it starts, so it holds no ayah.
    private var isRangeInvalid: Bool {
        guard mode == .byAyah else { return false }
        return fromSurahNumber > toSurahNumber || (fromSurahNumber == toSurahNumber && toAyahNumber < fromAyahNumber)
    }

    private var selectedSurah: Surah? {
        library.surahs.first { $0.number == selectedSurahNumber }
    }

    private var selectedSurahMaxAyahs: Int {
        library.surahAyahCounts[selectedSurahNumber] ?? 7
    }

    private var fromSurahMaxAyahs: Int {
        library.surahAyahCounts[fromSurahNumber] ?? 7
    }

    private var toSurahMaxAyahs: Int {
        library.surahAyahCounts[toSurahNumber] ?? 7
    }

    private var estimatedAyahCount: Int {
        switch mode {
        case .bySurah:
            return selectedSurahMaxAyahs
        case .byAyah:
            if fromSurahNumber == toSurahNumber {
                return max(1, toAyahNumber - fromAyahNumber + 1)
            } else if fromSurahNumber < toSurahNumber {
                var total = (library.surahAyahCounts[fromSurahNumber] ?? 0) - fromAyahNumber + 1
                for s in (fromSurahNumber + 1)..<toSurahNumber {
                    total += library.surahAyahCounts[s] ?? 0
                }
                total += toAyahNumber
                return max(1, total)
            } else {
                return 1
            }
        case .byPage:
            let pages = max(1, toPage - fromPage + 1)
            return pages * 15 // Average approximation
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                // MARK: - 1. Reading Range Section
                Section {
                    Picker("نمط التحديد", selection: $mode) {
                        ForEach(RangeMode.allCases) { m in
                            Text(m.title).tag(m)
                        }
                    }
                    .pickerStyle(.segmented)
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))

                    if mode == .bySurah {
                        // Full Surah Mode
                        VStack(alignment: .leading, spacing: 10) {
                            Text("اختر السورة لتسجيلها كاملة:")
                                .font(.caption.bold())
                                .foregroundColor(.secondary)

                            Picker("السورة", selection: $selectedSurahNumber) {
                                ForEach(library.surahs) { surah in
                                    Text("\(surah.number). \(surah.name)").tag(surah.number)
                                }
                            }
                            .pickerStyle(.menu)
                            .tint(.primary)

                            if let surah = selectedSurah {
                                let meta = AdvancedQuranSearchData.surahMetadata[surah.number]
                                HStack(spacing: 8) {
                                    Label("\(surah.ayahCount) آية", systemImage: "text.alignleft")
                                        .font(.caption.bold())
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 6)
                                        .background(Color.progress.opacity(0.12), in: Capsule())
                                        .foregroundColor(.progress)

                                    Label("ص \(surah.firstPage)", systemImage: "book.pages")
                                        .font(.caption)
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 6)
                                        .background(Color(uiColor: .tertiarySystemFill), in: Capsule())

                                    if let type = meta?.type {
                                        Text(type == .makkiyah ? "مَكِّيَّة" : "مَدَنِيَّة")
                                            .font(.caption.bold())
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 6)
                                            .background(Color(uiColor: .tertiarySystemFill), in: Capsule())
                                    }
                                }
                                .padding(.top, 2)
                            }
                        }
                        .padding(.vertical, 4)

                    } else if mode == .byAyah {
                        // From Ayah
                        VStack(alignment: .leading, spacing: 6) {
                            Text("بدء من:")
                                .font(.caption.bold())
                                .foregroundColor(.secondary)
                            HStack {
                                Picker("السورة", selection: $fromSurahNumber) {
                                    ForEach(library.surahs) { surah in
                                        Text("\(surah.number). \(surah.name)").tag(surah.number)
                                    }
                                }
                                .pickerStyle(.menu)
                                .tint(.primary)
                                .onChange(of: fromSurahNumber) { _, _ in
                                    fromAyahNumber = 1
                                    if toSurahNumber < fromSurahNumber {
                                        toSurahNumber = fromSurahNumber
                                        toAyahNumber = fromSurahMaxAyahs
                                    }
                                }

                                Spacer()

                                Stepper("آية: \(fromAyahNumber)", value: $fromAyahNumber, in: 1...fromSurahMaxAyahs)
                                    .fixedSize()
                            }
                        }
                        .padding(.vertical, 4)

                        // To Ayah
                        VStack(alignment: .leading, spacing: 6) {
                            Text("انتهاء عند:")
                                .font(.caption.bold())
                                .foregroundColor(.secondary)
                            HStack {
                                Picker("السورة", selection: $toSurahNumber) {
                                    ForEach(library.surahs.filter { $0.number >= fromSurahNumber }) { surah in
                                        Text("\(surah.number). \(surah.name)").tag(surah.number)
                                    }
                                }
                                .pickerStyle(.menu)
                                .tint(.primary)
                                .onChange(of: toSurahNumber) { _, _ in
                                    toAyahNumber = min(toAyahNumber, toSurahMaxAyahs)
                                }

                                Spacer()

                                Stepper("آية: \(toAyahNumber)", value: $toAyahNumber, in: 1...toSurahMaxAyahs)
                                    .fixedSize()
                            }
                        }
                        .padding(.vertical, 4)

                        // Quick full surah selector button
                        Button {
                            fromAyahNumber = 1
                            toSurahNumber = fromSurahNumber
                            toAyahNumber = fromSurahMaxAyahs
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: "checkmark.circle.fill")
                                Text("تحديد كامل السورة (\(fromSurahMaxAyahs) آية)")
                            }
                            .font(.caption.bold())
                            .foregroundColor(.progress)
                        }
                        .buttonStyle(.plain)
                        .padding(.vertical, 2)

                    } else {
                        // Page Mode
                        HStack {
                            Text("من صفحة")
                            Spacer()
                            Stepper("\(fromPage)", value: $fromPage, in: 1...604)
                                .fixedSize()
                                .onChange(of: fromPage) { _, newP in
                                    if toPage < newP { toPage = newP }
                                }
                        }

                        HStack {
                            Text("إلى صفحة")
                            Spacer()
                            Stepper("\(toPage)", value: $toPage, in: fromPage...604)
                                .fixedSize()
                        }
                    }

                    // Range Summary Badge
                    HStack {
                        Image(systemName: "book.pages.fill")
                            .foregroundColor(.progress)
                        Text(mode == .byPage ? "المجموع: \(toPage - fromPage + 1) صفحة" : "المجموع: \(estimatedAyahCount) آية")
                            .font(.subheadline.bold())
                            .foregroundColor(.primary)
                        Spacer()
                    }
                    .padding(.vertical, 2)

                    if isRangeInvalid {
                        Text("آخر آية في النطاق تسبق أول آية. عدّل النطاق ليشمل آية واحدة على الأقل.")
                            .font(.caption)
                            .foregroundColor(.red)
                    }
                } header: {
                    Text("الموضع المقروء")
                }

                // MARK: - 2. Time & Duration Section
                Section {
                    if onStageAddition == nil {
                        DatePicker(
                            "تاريخ ووقت القراءة",
                            selection: $sessionDate,
                            displayedComponents: [.date, .hourAndMinute]
                        )
                    } else if let initialDate {
                        HStack {
                            Text("اليوم المحدد")
                            Spacer()
                            Text(initialDate.formatted(.dateTime.weekday(.wide).day().month(.wide).year().locale(Locale(identifier: "ar"))))
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(.secondary)
                        }
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("مدة الجلسة")
                            Spacer()
                            Text("\(durationMinutes) دقيقة")
                                .font(.subheadline.bold())
                                .foregroundColor(.progress)
                        }

                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(quickDurations, id: \.self) { mins in
                                    FilterChip(isSelected: durationMinutes == mins) {
                                        durationMinutes = mins
                                    } label: {
                                        Text("\(mins) د")
                                    }
                                }
                            }
                            .padding(.vertical, 2)
                        }
                    }
                } header: {
                    Text("التوقيت والمدة")
                }

                // MARK: - 3. Additional Options Section
                Section {
                    Toggle(isOn: $isFromMemory) {
                        HStack(spacing: 12) {
                            Image(systemName: "brain.head.profile")
                                .foregroundColor(.insight)
                                .font(.title3)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("تلوتُ عن ظهر قلب (من الذاكرة)")
                                    .font(.subheadline.weight(.medium))
                                Text("حفظ أو مراجعة بدون الاستعانة بالمصحف")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                            }
                        }
                    }
                    .tint(.switchOn)
                } header: {
                    Text("طريقة التلاوة")
                }

                // MARK: - 4. Action Button
                Section {
                    Button(action: saveSession) {
                        HStack {
                            Spacer()
                            Image(systemName: "checkmark.circle.fill")
                            Text("تأكيد وتسجيل الجلسة")
                                .font(.headline)
                            Spacer()
                        }
                        .foregroundColor(.white)
                        .padding(.vertical, 6)
                    }
                    .listRowBackground(Color.progressFill)
                    .disabled(isRangeInvalid)

                    if let saveError {
                        Text(saveError)
                            .font(.caption)
                            .foregroundColor(.red)
                    }
                }
            }
            .navigationTitle("أضف جلسة قراءة")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("إلغاء") {
                        dismiss()
                    }
                }

                ToolbarItem(placement: .confirmationAction) {
                    Button("حفظ") {
                        saveSession()
                    }
                    .bold()
                    .tint(.progressFill)
                    .disabled(isRangeInvalid || isSaving)
                }
            }
        }
        .onAppear { PerfSignpost.event("screen.addReadingSession") }
    }

    private func saveSession() {
        guard !isRangeInvalid else { return }
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        saveError = nil

        if let onStageAddition {
            let staged: PendingDayReadingAddition?
            switch mode {
            case .bySurah:
                let name = selectedSurah?.name ?? "\(selectedSurahNumber)"
                staged = tracker.buildManualSessionAddition(
                    fromSurah: selectedSurahNumber,
                    fromAyah: 1,
                    toSurah: selectedSurahNumber,
                    toAyah: selectedSurahMaxAyahs,
                    durationMinutes: durationMinutes,
                    label: "سورة \(name) (\(selectedSurahMaxAyahs) آية) • \(durationMinutes) د",
                    library: library
                )
            case .byAyah:
                let fromName = library.surahs.first { $0.number == fromSurahNumber }?.name ?? "\(fromSurahNumber)"
                let toName = library.surahs.first { $0.number == toSurahNumber }?.name ?? "\(toSurahNumber)"
                let desc = fromSurahNumber == toSurahNumber
                    ? "\(fromName) (\(fromAyahNumber)–\(toAyahNumber))"
                    : "\(fromName):\(fromAyahNumber) – \(toName):\(toAyahNumber)"
                staged = tracker.buildManualSessionAddition(
                    fromSurah: fromSurahNumber,
                    fromAyah: fromAyahNumber,
                    toSurah: toSurahNumber,
                    toAyah: toAyahNumber,
                    durationMinutes: durationMinutes,
                    label: "\(desc) • \(durationMinutes) د",
                    library: library
                )
            case .byPage:
                let rangeLabel = fromPage == toPage ? "صفحة \(fromPage)" : "الصفحات \(fromPage)–\(toPage)"
                staged = tracker.buildManualPageRangeAddition(
                    fromPage: fromPage,
                    toPage: toPage,
                    durationMinutes: durationMinutes,
                    label: "\(rangeLabel) • \(durationMinutes) د",
                    library: library
                )
            }

            guard let addition = staged else {
                UINotificationFeedbackGenerator().notificationOccurred(.error)
                saveError = "لم تُسجَّل أي آية. تحقق من النطاق ثم حاول مرة أخرى."
                return
            }

            UINotificationFeedbackGenerator().notificationOccurred(.success)
            onStageAddition(addition)
            dismiss()
            return
        }

        guard !isSaving else { return }
        isSaving = true
        Task {
            defer { isSaving = false }
            let recorded: Int
            switch mode {
            case .bySurah:
                recorded = await tracker.recordManualSession(
                    fromSurah: selectedSurahNumber,
                    fromAyah: 1,
                    toSurah: selectedSurahNumber,
                    toAyah: selectedSurahMaxAyahs,
                    sessionDate: sessionDate,
                    durationMinutes: durationMinutes,
                    fromMemory: isFromMemory,
                    library: library
                )
            case .byAyah:
                recorded = await tracker.recordManualSession(
                    fromSurah: fromSurahNumber,
                    fromAyah: fromAyahNumber,
                    toSurah: toSurahNumber,
                    toAyah: toAyahNumber,
                    sessionDate: sessionDate,
                    durationMinutes: durationMinutes,
                    fromMemory: isFromMemory,
                    library: library
                )
            case .byPage:
                recorded = await tracker.recordManualPageRangeSession(
                    fromPage: fromPage,
                    toPage: toPage,
                    sessionDate: sessionDate,
                    durationMinutes: durationMinutes,
                    fromMemory: isFromMemory,
                    library: library
                )
            }

            // Nothing recorded (an empty range or a failed write) must not look like a saved session.
            guard recorded > 0 else {
                UINotificationFeedbackGenerator().notificationOccurred(.error)
                saveError = "لم تُسجَّل أي آية. تحقق من النطاق ثم حاول مرة أخرى."
                return
            }

            UINotificationFeedbackGenerator().notificationOccurred(.success)
            onSave()
            dismiss()
        }
    }
}

