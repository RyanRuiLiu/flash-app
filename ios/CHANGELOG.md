# Changelog

本文件记录面向使用者的显著变更，格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本遵循 [SemVer](https://semver.org/lang/zh-CN/)。

## [Unreleased]

### Added

- iOS 端首阶段（SwiftUI，最低 iOS 26）：胖乖生活登录（验证码 / Token 导入）、退出登录确认弹层、「使用积分抵扣」开关、首页洗衣机状态卡（三台预置机剩余时间与空闲状态）与扫一扫入口
- iOS 扫码（AVFoundation）：识别胖乖生活设备二维码，进入洗衣机选程序页；相机权限引导与闪光灯切换
- iOS 洗衣机选程序与支付：设备、洗衣类型、附加商品、实时价格与底部主按钮；AlipaySDK-iOS 支付宝支付与回跳结果解析；支付成功后登记运行中订单，主页卡可见剩余时间
- iOS 本地日志（ECS JSON 行文件，单文件 100 MB、保留 30 天、总量 1 GB）、会话与订单登记密文存储（Keychain 密钥 + AES-256-GCM）
- GitHub Actions 工作流：macOS runner 执行 CocoaPods 安装、构建与单元测试