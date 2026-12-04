import AppFoundation
import DesignSystem
import SwiftUI
import UIKit

public struct MutshabehatGroupEditorView: View {
    @Environment(\.dismiss) private var dismiss
    private let repository: MutshabehatRepository
    private let searchPort: (any QuranSearchPort)?
    private let metadata: (any QuranMetadataPort)?
    public let initialGroup: PersonalGroup?
    public let onSave: (PersonalGroup) -> Void
    public let onDelete: ((String) -> Void)?

    @State private var title: String = ""
    @State private var colorHex: String = "#55b94f"
    @State private var status: String = "draft"
    @State private var favorite: Bool = false
    @State private var completed: Bool = false
    @State private var note: String = ""
    @State private var unote: String = ""
    @State private var verses: [PersonalVerse] = []

    @State private var expandedVerseId: String? = nil
    @State private var showQuranSearch: Bool = false
    @State private var showAutoColor: Bool = false
    @State private var showWordLinker: Bool = false
    @State private var showDeleteConfirm: Bool = false
    @State private var validationError: String? = nil
    @State private var isSaving: Bool = false

    private let suggestedColors: [String] = [
        "#55b94f", "#4b63e6", "#c9a84c", "#7c3aed", "#15803d",
        "#2563eb", "#d92323", "#0f766e", "#9a5d00", "#1A4A6E"
    ]
    /// VoiceOver names for `suggestedColors`, same order.
    private let suggestedColorNames: [String] = [
        "أخضر", "أزرق", "ذهبي", "بنفسجي", "أخضر داكن",
        "أزرق ملكي", "أحمر", "فيروزي", "بني", "كحلي"
    ]

    private let partTypes: [(key: String, label: String, style: MutshabehatPartStyle?)] = [
        ("shared", "مشترك", .shared),
        ("diff", "اختلاف", .difference),
        ("diff2", "اختلاف ٢", .difference2),
        ("diff3", "اختلاف ٣", .difference3),
        ("addition", "زيادة", .addition),
        ("unique", "فريد", .unique),
        ("normal", "عادي", nil)
    ]

    public init(
        repository: MutshabehatRepository = .shared,
        searchPort: (any QuranSearchPort)? = nil,
        metadata: (any QuranMetadataPort)? = nil,
        group: PersonalGroup? = nil,
        onSave: @escaping (PersonalGroup) -> Void,
        onDelete: ((String) -> Void)? = nil
    ) {
        self.repository = repository
        self.searchPort = searchPort
        self.metadata = metadata
        self.initialGroup = group
        self.onSave = onSave
        self.onDelete = onDelete
    }

    public var body: some View {
        NavigationStack {
            Form {
                // Section: Basic Info
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("عنوان المتشابه")
                            .font(.caption.bold())
                            .foregroundStyle(.secondary)
                        TextField("مثال: الرجفة / الصيحة", text: $title)
                            .font(.headline)
                            .environment(\.layoutDirection, .rightToLeft)
                            .accessibilityIdentifier("mutshabehat-group-title-input")
                    }

                    // Color Picker
                    VStack(alignment: .leading, spacing: 8) {
                        Text("اللون المميّز")
                            .font(.caption.bold())
                            .foregroundStyle(.secondary)

                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(Array(suggestedColors.enumerated()), id: \.element) { index, c in
                                    let isSelected = colorHex.lowercased() == c.lowercased()
                                    Button {
                                        colorHex = c
                                    } label: {
                                        Circle()
                                            .fill(Color(hex: c))
                                            .frame(width: 32, height: 32)
                                            .overlay(
                                                Circle()
                                                    .stroke(Color.primary, lineWidth: isSelected ? 3 : 0)
                                            )
                                            .scaleEffect(isSelected ? 1.15 : 1.0)
                                            .frame(width: 44, height: 44)
                                            .contentShape(Circle())
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityLabel(suggestedColorNames[index])
                                    .accessibilityAddTraits(isSelected ? .isSelected : [])
                                }

                                Divider().frame(height: 24)

                                ColorPicker("مخصص", selection: Binding(
                                    get: { Color(hex: colorHex) },
                                    set: { newColor in
                                        if let hex = newColor.toHex() {
                                            colorHex = hex
                                        }
                                    }
                                ), supportsOpacity: false)
                                .labelsHidden()
                            }
                            .padding(.vertical, 4)
                        }
                    }

                    // Live Preview
                    HStack(spacing: 10) {
                        Circle()
                            .fill(Color(hex: colorHex))
                            .frame(width: 12, height: 12)
                        Text(title.trimmingCharacters(in: .whitespaces).isEmpty ? "عنوان المجموعة سيظهر هنا…" : title)
                            .font(.headline.bold())
                            .foregroundStyle(title.trimmingCharacters(in: .whitespaces).isEmpty ? .secondary : .primary)
                    }
                    .padding(.vertical, 4)
                } header: {
                    Text("بيانات المجموعة")
                }

                // Section: Status & Flags
                Section {
                    Toggle("مفضّلة", isOn: $favorite)
                    Toggle("مكتملة", isOn: $completed)
                    Picker("الحالة", selection: $status) {
                        Text("مسودة").tag("draft")
                        Text("منشورة").tag("published")
                        Text("مقفلة").tag("locked")
                    }
                } header: {
                    Text("الحالة والفرز")
                }

                // Section: Verses
                Section {
                    // Verse Tools
                    HStack(spacing: 8) {
                        Button {
                            showQuranSearch = true
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "magnifyingglass")
                                    .accessibilityHidden(true)
                                Text("إضافة من القرآن")
                            }
                            .font(.caption.bold())
                        }
                        .buttonStyle(.borderedProminent)

                        Button {
                            addBlankVerse()
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "plus")
                                    .accessibilityHidden(true)
                                Text("إضافة آية")
                            }
                            .font(.caption.bold())
                        }
                        .buttonStyle(.bordered)

                        Spacer()

                        if verses.count >= 2 {
                            Menu {
                                Button {
                                    showAutoColor = true
                                } label: {
                                    Label("تلوين تلقائي", systemImage: "wand.and.stars")
                                }

                                Button {
                                    showWordLinker = true
                                } label: {
                                    Label("ربط وتلوين الكلمات", systemImage: "paintbrush")
                                }
                            } label: {
                                Image(systemName: "slider.horizontal.3")
                                    .font(.callout.weight(.bold))
                                    .padding(8)
                                    .background(Color(uiColor: .tertiarySystemFill))
                                    .clipShape(Circle())
                                    .minimumHitTarget(overhang: 5)
                            }
                            .accessibilityLabel(Text("خيارات التلوين"))
                        }
                    }
                    .padding(.vertical, 4)

                    if verses.isEmpty {
                        Text("لا توجد آيات مضافة حتى الآن. يمكنك إضافة آيات من القرآن الكريم أو كتابتها يدوياً.")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .padding(.vertical, 8)
                    } else {
                        ForEach(Array(verses.enumerated()), id: \.element.id) { vIndex, verse in
                            VerseEditorRow(
                                verse: verse,
                                position: vIndex + 1,
                                isExpanded: expandedVerseId == verse.id,
                                partTypes: partTypes,
                                onToggleExpand: {
                                    withMotion {
                                        if expandedVerseId == verse.id {
                                            expandedVerseId = nil
                                        } else {
                                            expandedVerseId = verse.id
                                        }
                                    }
                                },
                                onUpdate: { updatedVerse in
                                    verses[vIndex] = updatedVerse
                                },
                                onMoveUp: vIndex > 0 ? {
                                    withMotion {
                                        verses.swapAt(vIndex, vIndex - 1)
                                    }
                                } : nil,
                                onMoveDown: vIndex < verses.count - 1 ? {
                                    withMotion {
                                        verses.swapAt(vIndex, vIndex + 1)
                                    }
                                } : nil,
                                onDelete: {
                                    withMotion {
                                        verses.remove(at: vIndex)
                                    }
                                }
                            )
                        }
                    }
                } header: {
                    Text("الآيات (\(verses.count))")
                }

                // Section: Notes
                Section {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("ملاحظة عامة")
                            .font(.caption.bold())
                            .foregroundStyle(.secondary)
                        TextEditor(text: $note)
                            .frame(minHeight: 65)
                            .environment(\.layoutDirection, .rightToLeft)
                    }

                    VStack(alignment: .leading, spacing: 6) {
                        HStack(spacing: 6) {
                            Circle()
                                .fill(Color.insight)
                                .frame(width: 8, height: 8)
                            Text("فائدة فريدة / إضافية")
                                .font(.caption.bold())
                                .foregroundStyle(Color.insight)
                        }
                        TextEditor(text: $unote)
                            .frame(minHeight: 65)
                            .environment(\.layoutDirection, .rightToLeft)
                    }
                } header: {
                    Text("الملاحظات والفوائد")
                }

                // Section: Danger Zone (Edit mode only)
                if initialGroup != nil {
                    Section {
                        Button(role: .destructive) {
                            showDeleteConfirm = true
                        } label: {
                            HStack {
                                Spacer()
                                Text("حذف هذه المجموعة نهائياً")
                                    .font(.subheadline.bold())
                                Spacer()
                            }
                        }
                        .disabled(isSaving)
                    }
                }
            }
            .navigationTitle(initialGroup == nil ? "مجموعة جديدة" : "تعديل المجموعة")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("إلغاء") { dismiss() }
                        .accessibilityIdentifier("mutshabehat-group-cancel-button")
                        .disabled(isSaving)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("حفظ") {
                        saveGroup()
                    }
                    .font(.headline.bold())
                    .accessibilityIdentifier("mutshabehat-group-save-button")
                    .disabled(isSaving)
                }
            }
            .sheet(isPresented: $showQuranSearch) {
                MutshabehatQuranSearchView(searchPort: searchPort, metadata: metadata) { newVerses in
                    verses.append(contentsOf: newVerses)
                }
            }
            .sheet(isPresented: $showAutoColor) {
                AutoColorPickerView(verses: verses) { aIdx, bIdx, partsA, partsB in
                    if aIdx < verses.count { verses[aIdx].parts = partsA }
                    if bIdx < verses.count { verses[bIdx].parts = partsB }
                }
            }
            .sheet(isPresented: $showWordLinker) {
                WordLinkerView(verses: verses) { updated in
                    verses = updated
                }
            }
            .alert("تأكيد الحذف", isPresented: $showDeleteConfirm) {
                Button("حذف", role: .destructive) {
                    deleteGroup()
                }
                Button("إلغاء", role: .cancel) {}
            } message: {
                Text("هل أنت متأكد من حذف هذه المجموعة نهائياً؟ لا يمكن التراجع عن هذا الإجراء.")
            }
            .alert("تنبيه", isPresented: Binding(
                get: { validationError != nil },
                set: { if !$0 { validationError = nil } }
            )) {
                Button("حسناً", role: .cancel) {}
            } message: {
                Text(validationError ?? "")
            }
            .onAppear {
                loadInitialState()
            }
        }
    }

    private func loadInitialState() {
        if let g = initialGroup {
            title = g.title
            colorHex = g.color
            status = g.status
            favorite = g.favorite
            completed = g.completed
            note = g.note ?? ""
            unote = g.unote ?? ""
            verses = g.verses
        } else {
            colorHex = suggestedColors.randomElement() ?? "#55b94f"
        }
    }

    private func addBlankVerse() {
        let newVerse = PersonalVerse(
            id: UUID().uuidString,
            surah: "",
            ayah: 1,
            label: nil,
            sortOrder: verses.count,
            parts: [PersonalPart(id: UUID().uuidString, type: "normal", text: "", sortOrder: 0)]
        )
        verses.append(newVerse)
        expandedVerseId = newVerse.id
    }

    private func saveGroup() {
        guard !isSaving else { return }
        let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanTitle.isEmpty else {
            validationError = "يرجى كتابة عنوان للمجموعة"
            return
        }

        let groupId = initialGroup?.id ?? UUID().uuidString
        let dateNow = SharedDateFormatters.shared.iso8601String(from: Date())

        let savedGroup = PersonalGroup(
            id: groupId,
            title: cleanTitle,
            color: colorHex,
            status: status,
            favorite: favorite,
            completed: completed,
            note: note.trimmingCharacters(in: .whitespaces).isEmpty ? nil : note,
            unote: unote.trimmingCharacters(in: .whitespaces).isEmpty ? nil : unote,
            createdAt: initialGroup?.createdAt ?? dateNow,
            updatedAt: dateNow,
            verses: verses
        )

        let repo = repository
        isSaving = true
        Task { @MainActor in
            defer { isSaving = false }
            // A failed write leaves the stored group untouched; stay open so nothing typed is lost.
            do {
                try await repo.saveGroup(savedGroup)
                onSave(savedGroup)
                dismiss()
            } catch {
                validationError = error.localizedDescription
            }
        }
    }

    private func deleteGroup() {
        guard !isSaving, let gid = initialGroup?.id else { return }
        let repo = repository
        isSaving = true
        Task { @MainActor in
            defer { isSaving = false }
            do {
                try await repo.deleteGroup(groupId: gid)
                onDelete?(gid)
                dismiss()
            } catch {
                validationError = error.localizedDescription
            }
        }
    }
}

// MARK: - Verse Editor Row

private struct VerseEditorRow: View {
    let verse: PersonalVerse
    /// The verse's 1-based place in the group, named in the move and delete buttons' VoiceOver labels.
    let position: Int
    let isExpanded: Bool
    let partTypes: [(key: String, label: String, style: MutshabehatPartStyle?)]
    let onToggleExpand: () -> Void
    let onUpdate: (PersonalVerse) -> Void
    let onMoveUp: (() -> Void)?
    let onMoveDown: (() -> Void)?
    let onDelete: () -> Void

    @State private var surah: String = ""
    @State private var ayah: Int = 1
    @State private var label: String = ""
    @State private var parts: [PersonalPart] = []

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            // Verse Header Row (Clickable to expand/collapse)
            HStack(spacing: 8) {
                Button(action: onToggleExpand) {
                    HStack(spacing: 6) {
                        Image(systemName: isExpanded ? "chevron.down.circle.fill" : "chevron.left.circle")
                            .foregroundColor(.accentColor)
                            .font(.subheadline)

                        Text(surah.isEmpty ? "سورة جديدة" : surah)
                            .font(.caption.bold())
                            .foregroundColor(.primary)

                        Text("— آية \(ayah)")
                            .font(.caption.monospacedDigit())
                            .foregroundColor(.secondary)

                        if !label.isEmpty {
                            Text("(\(label))")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                    }
                }
                .buttonStyle(.plain)

                Spacer()

                // Reordering & Deletion
                HStack(spacing: 4) {
                    if let onMoveUp = onMoveUp {
                        Button(action: onMoveUp) {
                            Image(systemName: "arrow.up")
                                .font(.caption2.weight(.bold))
                                .padding(4)
                                .minimumHitTarget(overhang: 12)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text("نقل الآية \(position) للأعلى"))
                    }

                    if let onMoveDown = onMoveDown {
                        Button(action: onMoveDown) {
                            Image(systemName: "arrow.down")
                                .font(.caption2.weight(.bold))
                                .padding(4)
                                .minimumHitTarget(overhang: 12)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text("نقل الآية \(position) للأسفل"))
                    }

                    Button(action: onDelete) {
                        Image(systemName: "trash")
                            .font(.caption2)
                            .foregroundColor(.danger)
                            .padding(4)
                            .minimumHitTarget(overhang: 12)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(Text("حذف الآية \(position)"))
                }
            }

            // Live Preview of parts
            ArabicDiffView(parts: parts)
                .padding(8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color(uiColor: .tertiarySystemBackground))
                .clipShape(RoundedRectangle(cornerRadius: 8))
                .onTapGesture(perform: onToggleExpand)
                .accessibilityAddTraits(.isButton)
                .accessibilityHint(isExpanded ? "انقر مرتين لإغلاق المحرر" : "انقر مرتين لتحرير الأجزاء")

            // Expanded Editor Form
            if isExpanded {
                VStack(alignment: .leading, spacing: 10) {
                    Divider()

                    // Surah, Ayah, Label inputs
                    HStack(spacing: 8) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("السورة")
                                .font(.caption2.bold())
                                .foregroundStyle(.secondary)
                            TextField("اسم السورة", text: $surah)
                                .textFieldStyle(.roundedBorder)
                                .environment(\.layoutDirection, .rightToLeft)
                                .onChange(of: surah) { notifyUpdate() }
                        }

                        VStack(alignment: .leading, spacing: 4) {
                            Text("رقم الآية")
                                .font(.caption2.bold())
                                .foregroundStyle(.secondary)
                            TextField("رقم الآية", value: $ayah, format: .number)
                                .textFieldStyle(.roundedBorder)
                                .keyboardType(.numberPad)
                                .onChange(of: ayah) { notifyUpdate() }
                        }
                        .frame(width: 75)

                        VStack(alignment: .leading, spacing: 4) {
                            Text("ملاحظة")
                                .font(.caption2.bold())
                                .foregroundStyle(.secondary)
                            TextField("اختياري", text: $label)
                                .textFieldStyle(.roundedBorder)
                                .environment(\.layoutDirection, .rightToLeft)
                                .onChange(of: label) { notifyUpdate() }
                        }
                    }

                    // Parts Editor
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("أجزاء الآية")
                                .font(.caption.bold())
                                .foregroundStyle(.secondary)
                            Spacer()
                            Button {
                                addPart()
                            } label: {
                                HStack(spacing: 2) {
                                    Image(systemName: "plus")
                                        .accessibilityHidden(true)
                                    Text("جزء")
                                }
                                .font(.caption.bold())
                            }
                        }

                        ForEach(Array(parts.enumerated()), id: \.element.id) { pIndex, part in
                            HStack(alignment: .top, spacing: 6) {
                                // Part Type Menu
                                Menu {
                                    ForEach(partTypes, id: \.key) { t in
                                        Button(t.label) {
                                            parts[pIndex].type = t.key
                                            notifyUpdate()
                                        }
                                    }
                                } label: {
                                    let style = MutshabehatPartStyle(rawType: part.type)
                                    let title = partTypes.first(where: { $0.key == part.type })?.label ?? (style?.title ?? "عادي")
                                    HStack(spacing: 4) {
                                        Circle()
                                            .fill(style != nil ? style!.foregroundColor : Color.gray)
                                            .frame(width: 8, height: 8)
                                        Text(title)
                                            .font(.caption2.bold())
                                            .foregroundStyle(style != nil ? style!.foregroundColor : Color.primary)
                                    }
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 7)
                                    .background(style != nil ? style!.backgroundColor : Color(uiColor: .tertiarySystemFill))
                                    .clipShape(RoundedRectangle(cornerRadius: 6))
                                }

                                // Text input for part
                                TextField("نص الجزء...", text: Binding(
                                    get: { part.text },
                                    set: { newText in
                                        parts[pIndex].text = newText
                                        notifyUpdate()
                                    }
                                ))
                                .font(MushafFontProvider.swiftUIFont(size: 19, relativeTo: .body))
                                .environment(\.layoutDirection, .rightToLeft)
                                .textFieldStyle(.roundedBorder)

                                // Up/Down/Delete Part
                                HStack(spacing: 2) {
                                    if pIndex > 0 {
                                        Button {
                                            parts.swapAt(pIndex, pIndex - 1)
                                            notifyUpdate()
                                        } label: {
                                            Image(systemName: "arrow.up")
                                                .font(.caption2)
                                                .padding(4)
                                                .minimumHitTarget(overhang: 12)
                                        }
                                        .accessibilityLabel(Text("نقل الجزء \(pIndex + 1) للأعلى"))
                                    }
                                    if pIndex < parts.count - 1 {
                                        Button {
                                            parts.swapAt(pIndex, pIndex + 1)
                                            notifyUpdate()
                                        } label: {
                                            Image(systemName: "arrow.down")
                                                .font(.caption2)
                                                .padding(4)
                                                .minimumHitTarget(overhang: 12)
                                        }
                                        .accessibilityLabel(Text("نقل الجزء \(pIndex + 1) للأسفل"))
                                    }
                                    Button {
                                        parts.remove(at: pIndex)
                                        notifyUpdate()
                                    } label: {
                                        Image(systemName: "xmark")
                                            .font(.caption2.weight(.bold))
                                            .foregroundColor(.danger)
                                            .padding(4)
                                            .minimumHitTarget(overhang: 12)
                                    }
                                    .accessibilityLabel(Text("حذف الجزء \(pIndex + 1)"))
                                }
                                .padding(.top, 4)
                            }
                        }
                    }
                }
                .padding(.top, 4)
            }
        }
        .padding(.vertical, 4)
        .onAppear {
            surah = verse.surah
            ayah = verse.ayah
            label = verse.label ?? ""
            parts = verse.parts
        }
        .onChange(of: verse) { _, newVerse in
            surah = newVerse.surah
            ayah = newVerse.ayah
            label = newVerse.label ?? ""
            parts = newVerse.parts
        }
    }

    private func addPart() {
        parts.append(PersonalPart(id: UUID().uuidString, type: "normal", text: "", sortOrder: parts.count))
        notifyUpdate()
    }

    private func notifyUpdate() {
        var updated = verse
        updated.surah = surah
        updated.ayah = ayah
        updated.label = label.trimmingCharacters(in: .whitespaces).isEmpty ? nil : label
        updated.parts = parts
        onUpdate(updated)
    }
}

// Extension to extract Hex string from SwiftUI Color
private extension Color {
    func toHex() -> String? {
        let uic = UIColor(self)
        guard let components = uic.cgColor.components, components.count >= 3 else {
            return nil
        }
        let r = Float(components[0])
        let g = Float(components[1])
        let b = Float(components[2])
        return String(format: "#%02lX%02lX%02lX", lroundf(r * 255), lroundf(g * 255), lroundf(b * 255))
    }
}
