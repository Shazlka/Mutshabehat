import AppFoundation
import DesignSystem
import SwiftUI
import UIKit

public struct CloudAccountView: View {
    public let account: CloudAccount
    public let metadata: (any QuranMetadataPort)?
    public let loginLogoURL: URL?
    public var isSetup: Bool

    @State private var confirmingGuestImport = false
    @State private var creating = false
    @State private var email = ""
    @State private var password = ""
    @State private var resetStatus: String?
    @State private var verificationStatus: String?
    @FocusState private var field: Field?
    @AppStorage(AppLanguage.storageKey) private var language = AppLanguage.defaultCode
    @Environment(\.openURL) private var openURL
    private enum Field { case email, password }

    public init(
        account: CloudAccount,
        metadata: (any QuranMetadataPort)? = nil,
        loginLogoURL: URL? = nil,
        isSetup: Bool = false
    ) {
        self.account = account
        self.metadata = metadata
        self.loginLogoURL = loginLogoURL
        self.isSetup = isSetup
    }

    private var arabic: Bool { language != AppLanguage.english.rawValue }
    private let accent = Color(red: 0.08, green: 0.30, blue: 0.34)

    private func submit() {
        guard !account.busy, !email.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, !password.isEmpty else { return }
        field = nil
        let (address, secret, create) = (email, password, creating)
        Task {
            await account.signIn(email: address, password: secret, create: create)
            password = ""
        }
    }

    public var body: some View {
        Group {
            if let config = account.configuration, account.accountID == nil {
                signInForm(recovery: config.origin.appending(path: "auth/recover"))
            } else {
                accountForm
            }
        }
        .navigationTitle(account.accountID == nil ? "" : "الحساب والمزامنة")
        .navigationBarTitleDisplayMode(.inline)
        .confirmationDialog("نسخ تقدّم الضيف إلى هذا الحساب؟", isPresented: $confirmingGuestImport, titleVisibility: .visible) {
            Button("نسخ التقدّم") { Task { await account.sync(importGuest: true) } }
        }
    }

    private func signInForm(recovery: URL) -> some View {
        ScrollView {
            VStack(spacing: 24) {
                VStack(spacing: 16) {
                    if let url = loginLogoURL, let logo = UIImage(contentsOfFile: url.path) {
                        Image(uiImage: logo).resizable().scaledToFit()
                            .frame(width: 76, height: 76)
                            .clipShape(RoundedRectangle(cornerRadius: 17))
                            .accessibilityHidden(true)
                    }
                    Text(verbatim: creating
                        ? (arabic ? "إنشاء حساب في القراءات" : "Create a Qiraat account")
                        : (arabic ? "تسجيل الدخول إلى القراءات" : "Sign in to Qiraat"))
                        .font(.title2.bold())
                        .multilineTextAlignment(.center)
                        .accessibilityAddTraits(.isHeader)
                }

                VStack(alignment: .leading, spacing: 8) {
                    Text(arabic ? "البريد الإلكتروني" : "Email address").font(.subheadline.weight(.semibold))
                    TextField(arabic ? "البريد الإلكتروني" : "Email address", text: $email,
                              prompt: Text(verbatim: ""))
                        .textContentType(.emailAddress)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .environment(\.layoutDirection, .leftToRight)
                        .focused($field, equals: .email)
                        .submitLabel(.next)
                        .onSubmit { field = .password }
                        .accessibilityIdentifier("cloud-email")
                        .modifier(CloudSignInField())
                    ViewThatFits(in: .horizontal) {
                        HStack { passwordTitle; Spacer(minLength: 8); recoveryButton(recovery) }
                        VStack(alignment: .leading, spacing: 6) { passwordTitle; recoveryButton(recovery) }
                    }
                    .padding(.top, 10)
                    SecureField(arabic ? "كلمة المرور" : "Password", text: $password, prompt: Text(verbatim: ""))
                        .textContentType(creating ? .newPassword : .password)
                        .environment(\.layoutDirection, .leftToRight)
                        .focused($field, equals: .password)
                        .submitLabel(.go)
                        .onSubmit(submit)
                        .accessibilityIdentifier("cloud-password")
                        .modifier(CloudSignInField())
                    if let resetStatus { Text(resetStatus).font(.footnote) }
                    if let error = account.error {
                        Text(error).font(.footnote).foregroundStyle(.red)
                    }
                    Button(action: submit) {
                        HStack {
                            if account.busy { ProgressView().tint(.white) }
                            Text(creating ? (arabic ? "إنشاء حساب" : "Create account") : (arabic ? "تسجيل الدخول" : "Sign in"))
                        }
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 48)
                    }
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.roundedRectangle(radius: 12))
                    .tint(accent)
                    .disabled(email.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || password.isEmpty)
                    .accessibilityIdentifier("cloud-submit")
                    .padding(.top, 10)
                }

                if !account.usesFirebase {
                    HStack(spacing: 12) {
                        Rectangle().fill(.quaternary).frame(height: 1)
                        Text(arabic ? "أو" : "or").font(.footnote).foregroundStyle(.secondary)
                        Rectangle().fill(.quaternary).frame(height: 1)
                    }.accessibilityHidden(true)

                    Button {
                        Task { await account.signInWithBrowser() }
                    } label: {
                        HStack(spacing: 10) {
                            Text(verbatim: "G").font(.headline.bold()).foregroundStyle(.blue)
                                .accessibilityHidden(true)
                            Text(arabic ? "المتابعة بحساب Google" : "Continue with Google")
                                .font(.subheadline.weight(.semibold))
                        }
                        .frame(maxWidth: .infinity, minHeight: 48)
                    }
                    .buttonStyle(.bordered)
                    .buttonBorderShape(.roundedRectangle(radius: 12))
                    .tint(.primary)
                    .accessibilityIdentifier("cloud-google")
                }

                Button {
                    creating.toggle()
                    password = ""
                    account.error = nil
                } label: {
                    let prompt = Text(creating
                        ? (arabic ? "لديك حساب؟ " : "Already have an account? ")
                        : (arabic ? "جديد في القراءات؟ " : "New to Qiraat? "))
                        .foregroundStyle(.secondary)
                    let action = Text(creating
                        ? (arabic ? "سجّل الدخول" : "Sign in")
                        : (arabic ? "أنشئ حسابًا" : "Create an account"))
                        .foregroundStyle(.blue)
                    Text("\(prompt)\(action)")
                        .font(.subheadline)
                        .multilineTextAlignment(.center)
                        .padding(.vertical, 8)
                }
                .accessibilityIdentifier("cloud-mode")
            }
            .frame(maxWidth: 390)
            .padding(.horizontal, 24)
            .padding(.vertical, 26)
            .frame(maxWidth: .infinity)
            .disabled(account.busy)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Color(uiColor: .systemGroupedBackground))
        .environment(\.layoutDirection, arabic ? .rightToLeft : .leftToRight)
    }

    private var passwordTitle: some View {
        Text(arabic ? "كلمة المرور" : "Password").font(.subheadline.weight(.semibold))
    }

    @ViewBuilder
    private func recoveryButton(_ url: URL) -> some View {
        if !creating {
            Button(arabic ? "نسيت كلمة المرور؟" : "Forgot password?") {
                if account.usesFirebase {
                    Task {
                        do {
                            try await account.sendFirebaseReset(email: email)
                            resetStatus = arabic ? "إذا كان الحساب موجودًا فسيصلك بريد لاستعادة كلمة المرور." :
                                "If the account exists, you’ll receive a password reset email."
                        } catch {
                            resetStatus = arabic ? "تعذر طلب استعادة كلمة المرور." : "Couldn’t request a password reset."
                        }
                    }
                } else {
                    openURL(url)
                }
            }
                .disabled(account.usesFirebase && email.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                .font(.footnote.weight(.medium))
                .accessibilityIdentifier("cloud-recovery")
        }
    }

    private var accountForm: some View {
        Form {
            if account.configuration == nil {
                Text("خدمة المزامنة غير مهيأة في هذا الإصدار.")
            } else {
                Section {
                    HStack(spacing: 14) {
                        Image(systemName: "person.crop.circle.fill").font(.system(size: 40)).foregroundStyle(.green)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(account.displayName ?? "").font(.headline).accessibilityIdentifier("cloud-name")
                            if let email = account.email {
                                Text(email).font(.subheadline).foregroundStyle(.secondary).accessibilityIdentifier("cloud-email-shown")
                            }
                            Label(account.busy ? "جاري المزامنة..." : "متزامن", systemImage: account.busy ? "arrow.triangle.2.circlepath" : "checkmark.circle.fill")
                                .font(.caption).foregroundStyle(account.busy ? Color.secondary : Color.green)
                        }
                    }
                }
                if account.usesFirebase {
                    Section {
                        Button(arabic ? "إرسال رسالة تأكيد البريد" : "Send verification email") {
                            Task {
                                do {
                                    try await account.sendFirebaseVerification()
                                    verificationStatus = arabic ? "تحقّق من بريدك لفتح رابط التأكيد." :
                                        "Check your inbox for the Firebase verification link."
                                } catch {
                                    verificationStatus = arabic ? "تعذّر إرسال رسالة التأكيد." :
                                        "Couldn’t send the verification email."
                                }
                            }
                        }
                        if let verificationStatus { Text(verificationStatus).font(.footnote) }
                    }
                }
                if isSetup {
                    Text("يمكنك نسخ تقدّم الضيف قبل فتح المصحف. إذا كان لديك تقدّم على جهاز آخر، اختر المتابعة لمزامنته.")
                    Button("متابعة", action: account.finishSetup)
                        .buttonStyle(.borderedProminent)
                }
                Section {
                    Button("مزامنة الآن") { Task { await account.sync() } }
                    if let last = account.lastSync {
                        Text(last, format: .dateTime)
                    }
                    Button("نسخ تقدّم الضيف إلى الحساب") { confirmingGuestImport = true }
                } footer: {
                    Text("يمكن نسخ تقدّم الضيف إلى قسم فارغ في الحساب. تبقى نسخة الضيف على الجهاز.")
                }
                ForEach(ProgressDataset.allCases, id: \.self) { item in
                    if account.conflicts[item] != nil {
                        Section(item.title) {
                            Text("تغيّر التقدّم على هذا الجهاز وفي السحابة. اختر النسخة التي تريد الاحتفاظ بها.")
                            Button("استخدام تقدّم هذا الجهاز") {
                                Task { await account.sync(resolution: .device, dataset: item) }
                            }
                            Button("استخدام تقدّم السحابة") {
                                Task { await account.sync(resolution: .cloud, dataset: item) }
                            }
                        }
                    }
                }
                Button("تسجيل الخروج", role: .destructive) { account.signOut() }
            }
            if account.busy { ProgressView() }
            if let error = account.error { Text(error).foregroundStyle(.red) }
        }
        .disabled(account.busy)
    }
}

private struct CloudSignInField: ViewModifier {
    func body(content: Content) -> some View {
        content
            .padding(.horizontal, 14)
            .frame(minHeight: 52)
            .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
            .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(Color(uiColor: .separator), lineWidth: 1) }
    }
}
