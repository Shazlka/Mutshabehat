import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

public struct KhatmaCelebrationView: View {
    public let completedKhatma: KhatmaRecord?
    public let onStartNewKhatma: () -> Void
    public let onViewStatistics: () -> Void

    @Environment(\.dismiss) private var dismiss

    public init(
        completedKhatma: KhatmaRecord?,
        onStartNewKhatma: @escaping () -> Void,
        onViewStatistics: @escaping () -> Void
    ) {
        self.completedKhatma = completedKhatma
        self.onStartNewKhatma = onStartNewKhatma
        self.onViewStatistics = onViewStatistics
    }

    public var body: some View {
        ZStack {
            Color(uiColor: .systemGroupedBackground)
                .ignoresSafeArea()

            VStack(spacing: 24) {
                Spacer()

                // Traditional illuminated Islamic crest
                VStack(spacing: 12) {
                    Image(systemName: "book.pages.fill")
                        .scaledFont(size: 64)
                        .foregroundColor(Color.accentColor)

                    Text("الْحَمْدُ لِلَّهِ")
                        .scaledFont(size: 32, weight: .bold)
                        .foregroundColor(.primary)

                    Text("تَمَّتْ خَتْمَةُ الْقُرْآنِ الْكَرِيمِ بِحَمْدِ اللَّهِ وَتَوْفِيقِهِ")
                        .font(.title3.weight(.medium))
                        .foregroundStyle(Color(uiColor: .mushafGold))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                }

                if let khatma = completedKhatma {
                    VStack(spacing: 14) {
                        Text("الختمة رقم \(khatma.khatmaNumber)")
                            .font(.headline)
                            .foregroundColor(.primary)

                        Divider()

                        HStack {
                            DetailItem(
                                title: "تاريخ البدء",
                                value: SharedDateFormatters.shared.mediumDateString(from: khatma.startedAt, language: .arabic)
                            )
                            Spacer()
                            DetailItem(
                                title: "تاريخ الختم",
                                value: SharedDateFormatters.shared.mediumDateString(from: khatma.completedAt ?? Date(), language: .arabic)
                            )
                            Spacer()
                            DetailItem(title: "المدة", value: "\(khatma.durationInDays) يوماً")
                        }
                    }
                    .padding(20)
                    .background(Color(uiColor: .secondarySystemGroupedBackground))
                    .cornerRadius(16)
                    .overlay(
                        RoundedRectangle(cornerRadius: 16)
                            .stroke(Color(uiColor: .mushafGold).opacity(0.3), lineWidth: 1)
                    )
                    .padding(.horizontal, 24)
                }

                Spacer()

                // Actions
                VStack(spacing: 12) {
                    Button {
                        onStartNewKhatma()
                        dismiss()
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "arrow.clockwise")
                            Text("بدء ختمة جديدة")
                        }
                        .font(.headline.bold())
                        .foregroundColor(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 14)
                        .background(Color.accentColor)
                        .cornerRadius(14)
                    }

                    Button {
                        dismiss()
                        onViewStatistics()
                    } label: {
                        Text("عرض الإحصائيات")
                            .font(.subheadline.bold())
                            .foregroundColor(.primary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(Color(uiColor: .secondarySystemGroupedBackground))
                            .cornerRadius(14)
                    }
                }
                .padding(.horizontal, 24)
                .padding(.bottom, 20)
            }
        }
    }
}

private struct DetailItem: View {
    let title: String
    let value: String

    var body: some View {
        VStack(spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundColor(.secondary)
            Text(value)
                .font(.subheadline.weight(.bold))
                .foregroundColor(.primary)
        }
    }
}
