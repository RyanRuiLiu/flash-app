import SwiftUI

/// 设置页：配置平铺壳层；各数据源包提供自己的设置分区，在此拼装。
/// 首阶段仅接入胖乖生活分区。
struct SettingsView: View {
    let onNavigateBack: () -> Void
    @StateObject private var settingsViewModel: PenguinLifeSettingsViewModel

    init(
        onNavigateBack: @escaping () -> Void,
        viewModel: @autoclosure @escaping () -> PenguinLifeSettingsViewModel
    ) {
        self.onNavigateBack = onNavigateBack
        _settingsViewModel = StateObject(wrappedValue: viewModel())
    }

    var body: some View {
        VStack(spacing: 0) {
            FlashTopBar(title: "设置", onBack: onNavigateBack)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    PenguinLifeSettingsSectionView(viewModel: settingsViewModel)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.bottom, FlashTokens.spacingXLarge)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background(FlashColors.background.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }
}