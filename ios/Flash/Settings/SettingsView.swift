import SwiftUI

/// 设置页：配置平铺壳层；各数据源包提供自己的设置分区，在此拼装。
/// 分区顺序：胖乖生活、星火助手、浴室状态。
struct SettingsView: View {
    let onNavigateBack: () -> Void
    @StateObject private var settingsViewModel: PenguinLifeSettingsViewModel
    @ObservedObject var xinghuoSettingsViewModel: XinghuoSettingsViewModel
    @ObservedObject var showerSettingsViewModel: ShowerSettingsViewModel

    init(
        onNavigateBack: @escaping () -> Void,
        viewModel: @autoclosure @escaping () -> PenguinLifeSettingsViewModel,
        xinghuoSettingsViewModel: XinghuoSettingsViewModel,
        showerSettingsViewModel: ShowerSettingsViewModel
    ) {
        self.onNavigateBack = onNavigateBack
        _settingsViewModel = StateObject(wrappedValue: viewModel())
        self.xinghuoSettingsViewModel = xinghuoSettingsViewModel
        self.showerSettingsViewModel = showerSettingsViewModel
    }

    var body: some View {
        VStack(spacing: 0) {
            FlashTopBar(title: "设置", onBack: onNavigateBack)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    PenguinLifeSettingsSectionView(viewModel: settingsViewModel)
                    XinghuoSettingsSectionView(viewModel: xinghuoSettingsViewModel)
                    ShowerSettingsSectionView(viewModel: showerSettingsViewModel)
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