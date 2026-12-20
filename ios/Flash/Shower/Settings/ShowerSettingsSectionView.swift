import SwiftUI

/// 浴室状态设置分区：Ryan Liu 账号登录态、账密组增删与排序、保存。
struct ShowerSettingsSectionView: View {
    @ObservedObject var viewModel: ShowerSettingsViewModel
    @Environment(\.openURL) private var openURL

    init(viewModel: ShowerSettingsViewModel) {
        self.viewModel = viewModel
    }

    var body: some View {
        let uiState = viewModel.uiState
        Section("浴室状态") {
            accountRow(uiState)
            if uiState.isLoggedIn {
                accountIdRow(uiState)
            }
            pairRows(uiState)
            actionsRow(uiState)
        }
    }

    @MainActor
    private func observeMessages() async {
        for await message in viewModel.messages.values {
            if Task.isCancelled { break }
            FlashToastCenter.shared.show(message)
        }
    }

    @MainActor
    private func observeBrowserUrls() async {
        for await urlString in viewModel.browserUrls.values {
            if Task.isCancelled { break }
            if let url = URL(string: urlString) {
                openURL(url)
            }
        }
    }

    private func accountRow(_ uiState: ShowerSettingsUiState) -> some View {
        HStack(spacing: FlashTokens.spacingMedium) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Ryan Liu 账号")
                    .foregroundStyle(FlashColors.label)
                Text(uiState.isLoggedIn ? uiState.accountLabel : "未登录")
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(FlashColors.secondaryLabel)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            Spacer(minLength: 0)
            Button(uiState.isLoggedIn ? "退出登录" : "登录") {
                viewModel.onAction(uiState.isLoggedIn ? .logout : .login)
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
        }
        .task {
            await observeMessages()
        }
        .task {
            await observeBrowserUrls()
        }
    }

    private func accountIdRow(_ uiState: ShowerSettingsUiState) -> some View {
        Button {
            viewModel.copyAccountId()
        } label: {
            HStack(spacing: FlashTokens.spacingMedium) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("账号 ID")
                        .foregroundStyle(FlashColors.label)
                    Text(uiState.accountId)
                        .font(FlashTypography.bodyMedium)
                        .foregroundStyle(FlashColors.secondaryLabel)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
                Spacer(minLength: 0)
                Image(systemName: "doc.on.doc")
                    .foregroundStyle(FlashColors.secondaryLabel)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(uiState.accountId.trimmedNonBlank == nil)
        .accessibilityLabel("复制账号 ID")
    }

    private func pairRows(_ uiState: ShowerSettingsUiState) -> some View {
        ForEach(uiState.pairInputs.indices, id: \.self) { index in
            pairRow(index: index)
        }
        .onDelete { offsets in
            for index in offsets.sorted(by: >) {
                viewModel.onAction(.removePair(index: index))
            }
        }
        .onMove { source, destination in
            guard let from = source.first else { return }
            let to = destination > from ? destination - 1 : destination
            guard to != from else { return }
            viewModel.onAction(.reorderPair(from: from, to: to))
        }
    }

    private func pairRow(index: Int) -> some View {
        VStack(spacing: FlashTokens.spacingXSmall) {
            LabeledContent("学号") {
                TextField("请输入学号", text: studentIdBinding(index: index))
                    .textContentType(.username)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .multilineTextAlignment(.trailing)
            }
            LabeledContent("密码") {
                SecureField("请输入密码", text: passwordBinding(index: index))
                    .textContentType(.password)
                    .keyboardType(.numberPad)
                    .multilineTextAlignment(.trailing)
            }
        }
        .padding(.vertical, 2)
    }

    private func studentIdBinding(index: Int) -> Binding<String> {
        Binding(
            get: {
                let inputs = viewModel.uiState.pairInputs
                guard inputs.indices.contains(index) else { return "" }
                return inputs[index].studentId
            },
            set: { value in
                viewModel.onAction(.studentIdChange(index: index, value: value))
            }
        )
    }

    private func passwordBinding(index: Int) -> Binding<String> {
        Binding(
            get: {
                let inputs = viewModel.uiState.pairInputs
                guard inputs.indices.contains(index) else { return "" }
                return inputs[index].password
            },
            set: { value in
                viewModel.onAction(.passwordChange(index: index, value: value))
            }
        )
    }

    private func actionsRow(_ uiState: ShowerSettingsUiState) -> some View {
        HStack(spacing: FlashTokens.spacingMedium) {
            Button("添加账号") {
                viewModel.onAction(.addPair)
            }
            .buttonStyle(.bordered)
            .controlSize(.large)
            .buttonBorderShape(.capsule)
            .frame(maxWidth: .infinity)
            Button {
                viewModel.onAction(.saveCredentials)
            } label: {
                HStack(spacing: FlashTokens.spacingXSmall) {
                    if uiState.isSaving {
                        ProgressView()
                            .controlSize(.small)
                            .tint(FlashColors.onAccent)
                    }
                    Text(uiState.isSaving ? "保存中…" : "保存")
                }
                .font(FlashTypography.labelLarge)
                .foregroundStyle(FlashColors.onAccent)
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .buttonBorderShape(.capsule)
            .tint(FlashColors.accent)
            .disabled(!uiState.canSave)
            .frame(maxWidth: .infinity)
        }
        .padding(.vertical, 4)
    }
}