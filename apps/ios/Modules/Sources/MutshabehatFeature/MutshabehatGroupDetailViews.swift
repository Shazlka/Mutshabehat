import AppFoundation
import DesignSystem
import SwiftUI

// MARK: - Full Page Detail Sheets

public struct PersonalGroupDetailView: View {
    public let group: PersonalGroup
    public let onEdit: (PersonalGroup) -> Void
    public let onToggleFavorite: (PersonalGroup) -> Void

    private let surahsText: String
    private let themeColor: Color

    public init(
        group: PersonalGroup,
        onEdit: @escaping (PersonalGroup) -> Void,
        onToggleFavorite: @escaping (PersonalGroup) -> Void
    ) {
        self.group = group
        self.onEdit = onEdit
        self.onToggleFavorite = onToggleFavorite
        self.surahsText = group.verses.map(\.surah).removingDuplicates().joined(separator: " • ")
        self.themeColor = MutshabehatMagazineTheme.color(for: group.id, customColor: group.color)
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                // Header card
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 8) {
                        if !surahsText.isEmpty {
                            Text(surahsText)
                                .font(.headline.bold())
                                .foregroundStyle(themeColor)
                        }
                        Spacer()
                        Text("\(group.verses.count) مواضع")
                            .font(.caption.bold())
                            .padding(.horizontal, 10)
                            .padding(.vertical, 4)
                            .background(Color(uiColor: .tertiarySystemFill), in: Capsule())

                        Button {
                            onToggleFavorite(group)
                        } label: {
                            Image(systemName: group.favorite ? "star.fill" : "star")
                                .foregroundColor(group.favorite ? .favorite : .secondary)
                                .font(.title3)
                                .minimumHitTarget(overhang: 10)
                        }
                        .accessibilityLabel(group.favorite ? Text("إزالة من المفضلة") : Text("إضافة إلى المفضلة"))
                        .accessibilityAddTraits(group.favorite ? .isSelected : [])
                    }

                    Text(verbatim: group.title)
                        .font(.title2.bold())
                        .foregroundStyle(.primary)

                    if let note = group.note, !note.trimmingCharacters(in: .whitespaces).isEmpty {
                        HStack(alignment: .top, spacing: 8) {
                            Image(systemName: "note.text")
                                .foregroundColor(.secondary)
                                .accessibilityHidden(true)
                            Text(note)
                                .font(.subheadline)
                                .foregroundColor(.secondary)
                        }
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color(uiColor: .tertiarySystemFill).opacity(0.6), in: RoundedRectangle(cornerRadius: 10))
                    }
                }
                .padding(18)
                .background(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(themeColor.opacity(0.12))
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .stroke(themeColor.opacity(0.35), lineWidth: 1.2)
                )

                // Verses Section
                VStack(alignment: .leading, spacing: 14) {
                    Text("المواضع والآيات المتشابهة")
                        .font(.headline.bold())
                        .foregroundColor(.primary)

                    ForEach(group.verses) { verse in
                        VerseDetailCard(surah: verse.surah, ayah: verse.ayah, label: verse.label, parts: verse.parts, color: themeColor)
                    }
                }
            }
            .padding(16)
        }
        .background(Color(uiColor: .systemGroupedBackground))
        .navigationTitle(group.title.isEmpty ? "تفاصيل المتشابهة" : group.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    onEdit(group)
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "pencil")
                            .accessibilityHidden(true)
                        Text("تعديل")
                    }
                }
            }
        }
    }
}

public struct AutomatedGroupDetailView: View {
    public let group: AutomatedGroup
    public let onCopyToPersonal: (AutomatedGroup) -> Void

    private let surahsText: String
    private let themeColor: Color

    public init(
        group: AutomatedGroup,
        onCopyToPersonal: @escaping (AutomatedGroup) -> Void
    ) {
        self.group = group
        self.onCopyToPersonal = onCopyToPersonal
        self.surahsText = group.surahs.joined(separator: " • ")
        self.themeColor = MutshabehatMagazineTheme.color(for: String(group.id), customColor: group.color)
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                // Header card
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 8) {
                        if !surahsText.isEmpty {
                            Text(surahsText)
                                .font(.headline.bold())
                                .foregroundStyle(themeColor)
                        }
                        Spacer()
                        Text("\(group.verses.count) مواضع")
                            .font(.caption.bold())
                            .padding(.horizontal, 10)
                            .padding(.vertical, 4)
                            .background(Color(uiColor: .tertiarySystemFill), in: Capsule())

                        if group.copied {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundColor(.progress)
                                .accessibilityLabel(Text("منسوخة"))
                        }
                    }

                    Text(verbatim: group.title)
                        .font(.title2.bold())
                        .foregroundStyle(.primary)

                    HStack {
                        Label("قاعدة آلية رسمية", systemImage: "sparkles")
                            .font(.caption.bold())
                            .foregroundColor(.insight)
                        Spacer()
                        Button {
                            onCopyToPersonal(group)
                        } label: {
                            Label(group.copied ? "تم النسخ" : "نسخ للمجموعات الخاصة", systemImage: "plus.square.on.square")
                                .font(.caption.bold())
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(.insight)
                    }
                }
                .padding(18)
                .background(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(themeColor.opacity(0.12))
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .stroke(themeColor.opacity(0.35), lineWidth: 1.2)
                )

                // Verses Section
                VStack(alignment: .leading, spacing: 14) {
                    Text("المواضع والآيات المتشابهة")
                        .font(.headline.bold())
                        .foregroundColor(.primary)

                    ForEach(Array(group.verses.enumerated()), id: \.offset) { _, verse in
                        VerseDetailCard(surah: verse.surah, ayah: verse.ayah, label: verse.label, parts: verse.parts, color: themeColor)
                    }
                }
            }
            .padding(16)
        }
        .background(Color(uiColor: .systemGroupedBackground))
        .navigationTitle(group.title.isEmpty ? "تفاصيل المتشابهة الآلية" : group.title)
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// One verse of a group: its place, optional label and the colour-coded text.
private struct VerseDetailCard: View {
    let surah: String
    let ayah: Int
    let label: String?
    let parts: [PersonalPart]
    let color: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("\(surah) - آية \(ArabicDigits.string(ayah))", systemImage: "book.fill")
                    .font(.subheadline.bold())
                    .foregroundColor(color)

                Spacer()

                if let label, !label.isEmpty {
                    Text(label)
                        .font(.caption2.bold())
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(Color(uiColor: .tertiarySystemFill), in: Capsule())
                }
            }

            Divider()

            ArabicDiffView(parts: parts)
                .padding(.vertical, 2)
        }
        .padding(16)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
    }
}
