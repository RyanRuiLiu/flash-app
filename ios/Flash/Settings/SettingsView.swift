import SwiftUI
import UIKit

/// 设置页：系统分组表单；各数据源包提供自己的设置分区，在此拼装。
/// 分区顺序：胖乖生活、星火助手、浴室状态。
struct SettingsView: View {
    @StateObject private var settingsViewModel: PenguinLifeSettingsViewModel
    @ObservedObject var xinghuoSettingsViewModel: XinghuoSettingsViewModel
    @ObservedObject var showerSettingsViewModel: ShowerSettingsViewModel

    init(
        viewModel: @autoclosure @escaping () -> PenguinLifeSettingsViewModel,
        xinghuoSettingsViewModel: XinghuoSettingsViewModel,
        showerSettingsViewModel: ShowerSettingsViewModel
    ) {
        _settingsViewModel = StateObject(wrappedValue: viewModel())
        self.xinghuoSettingsViewModel = xinghuoSettingsViewModel
        self.showerSettingsViewModel = showerSettingsViewModel
    }

    var body: some View {
        Form {
            PenguinLifeSettingsSectionView(viewModel: settingsViewModel)
            XinghuoSettingsSectionView(viewModel: xinghuoSettingsViewModel)
            ShowerSettingsSectionView(viewModel: showerSettingsViewModel)
        }
        .navigationTitle("设置")
        .navigationBarTitleDisplayMode(.inline)
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
            if showerSettingsViewModel.uiState.pairInputs.count > 1 {
                ToolbarItem(placement: .topBarTrailing) {
                    EditButton()
                }
            }
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("完成") {
                    UIApplication.shared.sendAction(
                        #selector(UIResponder.resignFirstResponder),
                        to: nil,
                        from: nil,
                        for: nil
                    )
                }
            }
        }
    }
}