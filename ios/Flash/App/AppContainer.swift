import Foundation

/// 应用依赖容器：组装偏好、加解密、会话、远端数据源、仓储、支付网关与各页面 ViewModel 依赖。
@MainActor
final class AppContainer {
    static let shared = AppContainer()

    let preferences: FlashPreferences
    let secretCipher: FlashSecretCipher
    let sessionHolder: PenguinLifeSessionHolder
    let localSessionStore: PenguinLifeLocalSessionStore
    let remoteDataSource: PenguinLifeRemoteDataSource
    let sessionRepository: PenguinLifeSessionRepository
    let deviceRepository: PenguinLifeDeviceRepository
    let orderRepository: PenguinLifeWasherOrderRepository
    let devicePreferences: PenguinLifeDevicePreferences
    let runningOrderStore: PenguinLifeWasherRunningOrderStore
    let scannedStore: PenguinLifeWasherScannedStore
    let lastSkuStore: PenguinLifeWasherLastSkuStore
    let coordinator: PenguinLifeWasherSessionCoordinator
    let washerCardViewModel: PenguinLifeWasherCardViewModel
    let balanceRepository: PenguinLifeBalanceRepository
    let balanceCardViewModel: PenguinLifeBalanceCardViewModel
    let waterDetailCache: PenguinLifeWaterDetailCache
    let waterRepository: PenguinLifeWaterRepository
    let waterSyncRepository: PenguinLifeWaterSyncRepository
    let waterFilterStore: PenguinLifeWaterFilterStore
    let waterCardViewModel: PenguinLifeWaterCardViewModel
    let dispenseController: PenguinLifeDispenseController
    let deviceControlViewModel: PenguinLifeDeviceControlCardViewModel
    let xinghuoSessionHolder: XinghuoSessionHolder
    let xinghuoLocalDataSource: XinghuoLocalDataSource
    let xinghuoRemoteDataSource: XinghuoRemoteDataSource
    let xinghuoRepository: XinghuoRepository
    let xinghuoSettingsViewModel: XinghuoSettingsViewModel
    let showerAuthRepository: ShowerAuthRepository
    let showerRepository: ShowerRepository
    let showerForegroundWatcher: ShowerAppForegroundWatcher
    let showerStatusCardViewModel: ShowerStatusCardViewModel
    let showerSettingsViewModel: ShowerSettingsViewModel

    private init() {
        let preferences = FlashPreferences()
        self.preferences = preferences
        let sessionHolder = PenguinLifeSessionHolder()
        self.sessionHolder = sessionHolder
        let secretCipher = FlashKeychainSecretCipher(keyAlias: "flash")
        self.secretCipher = secretCipher
        let localSessionStore = PenguinLifeLocalSessionStore(
            preferences: preferences,
            sessionHolder: sessionHolder,
            secretCipher: secretCipher
        )
        self.localSessionStore = localSessionStore
        // 启动即触发本地会话水合；HTTP 首请求经 Holder 水合门控等待。
        localSessionStore.hydrate()
        let apiClient = PenguinLifeApiClient(
            sessionProvider: sessionHolder,
            phoneBrand: { "Apple" }
        )
        let remoteDataSource = PenguinLifeRemoteDataSource(api: apiClient, sessionHolder: sessionHolder)
        self.remoteDataSource = remoteDataSource
        let sessionRepository = PenguinLifeSessionRepository(
            remote: remoteDataSource,
            sessionHolder: sessionHolder,
            localStore: localSessionStore
        )
        self.sessionRepository = sessionRepository
        let deviceRepository = PenguinLifeDeviceRepositoryImpl(remote: remoteDataSource)
        self.deviceRepository = deviceRepository
        let orderRepository = PenguinLifeWasherOrderRepositoryImpl(remote: remoteDataSource)
        self.orderRepository = orderRepository
        let devicePreferences = PenguinLifeDevicePreferences(preferences: preferences)
        self.devicePreferences = devicePreferences
        let runningOrderStore = PenguinLifeWasherRunningOrderStore(
            preferences: preferences,
            secretCipher: secretCipher
        )
        self.runningOrderStore = runningOrderStore
        let scannedStore = PenguinLifeWasherScannedStore(
            preferences: preferences,
            secretCipher: secretCipher
        )
        self.scannedStore = scannedStore
        let lastSkuStore = PenguinLifeWasherLastSkuStoreImpl(preferences: preferences)
        self.lastSkuStore = lastSkuStore
        let waterSyncRepository = PenguinLifeWaterSyncRepositoryImpl(remote: remoteDataSource)
        self.waterSyncRepository = waterSyncRepository
        let xinghuoSessionHolder = XinghuoSessionHolder()
        self.xinghuoSessionHolder = xinghuoSessionHolder
        let xinghuoLocalDataSource = XinghuoLocalDataSource(
            preferences: preferences,
            sessionHolder: xinghuoSessionHolder,
            secretCipher: secretCipher
        )
        xinghuoLocalDataSource.hydrate()
        self.xinghuoLocalDataSource = xinghuoLocalDataSource
        let xinghuoApiClient = XinghuoApiClient(sessionHolder: xinghuoSessionHolder)
        let xinghuoRemoteDataSource = XinghuoRemoteDataSource(api: xinghuoApiClient)
        self.xinghuoRemoteDataSource = xinghuoRemoteDataSource
        let xinghuoRepository = XinghuoRepositoryImpl(
            local: xinghuoLocalDataSource,
            remote: xinghuoRemoteDataSource,
            sessionHolder: xinghuoSessionHolder
        )
        self.xinghuoRepository = xinghuoRepository
        self.xinghuoSettingsViewModel = XinghuoSettingsViewModel(repository: xinghuoRepository)
        self.coordinator = PenguinLifeWasherSessionCoordinator(
            deviceRepository: deviceRepository,
            orderRepository: orderRepository,
            paymentGateway: PenguinLifeAlipayGateway.shared,
            lastSkuStore: lastSkuStore,
            payTokenProvider: XinghuoWasherPayTokenProvider(
                repository: xinghuoRepository,
                remote: xinghuoRemoteDataSource
            ),
            runningOrderStore: runningOrderStore
        )
        self.washerCardViewModel = PenguinLifeWasherCardViewModel(
            deviceRepository: deviceRepository,
            orderRepository: orderRepository,
            sessionHolder: sessionHolder,
            runningOrderStore: runningOrderStore,
            scannedStore: scannedStore,
            networkWatcher: NetworkWatcher.shared
        )
        let balanceRepository = PenguinLifeBalanceRepositoryImpl(remote: remoteDataSource)
        self.balanceRepository = balanceRepository
        self.balanceCardViewModel = PenguinLifeBalanceCardViewModel(
            balanceRepository: balanceRepository,
            sessionHolder: sessionHolder,
            networkWatcher: NetworkWatcher.shared
        )
        let waterDetailCache = PenguinLifeWaterDetailCache(preferences: preferences)
        self.waterDetailCache = waterDetailCache
        let waterRepository = PenguinLifeWaterRepositoryImpl(
            remote: remoteDataSource,
            detailCache: waterDetailCache
        )
        self.waterRepository = waterRepository
        let waterFilterStore = PenguinLifeWaterFilterStore(preferences: preferences)
        self.waterFilterStore = waterFilterStore
        self.waterCardViewModel = PenguinLifeWaterCardViewModel(
            waterRepository: waterRepository,
            sessionHolder: sessionHolder,
            filterStore: waterFilterStore,
            networkWatcher: NetworkWatcher.shared
        )
        let dispenseController = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: waterSyncRepository
        )
        self.dispenseController = dispenseController
        self.deviceControlViewModel = PenguinLifeDeviceControlCardViewModel(
            controller: dispenseController,
            preferences: devicePreferences
        )
        let showerSecretCipher = FlashKeychainSecretCipher(keyAlias: "remote_shower_credentials")
        let showerAuthSessionHolder = ShowerAuthSessionHolder()
        let showerCredentialsHolder = ShowerCredentialsHolder()
        let showerLocalDataSource = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: showerCredentialsHolder,
            secretCipher: showerSecretCipher
        )
        showerLocalDataSource.hydrate()
        let showerAuthLocalDataSource = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: showerAuthSessionHolder,
            secretCipher: showerSecretCipher
        )
        showerAuthLocalDataSource.hydrate()
        let showerAuthRepository = ShowerAuthRepositoryImpl(
            localDataSource: showerAuthLocalDataSource,
            remoteDataSource: ShowerAuthRemoteDataSource()
        )
        self.showerAuthRepository = showerAuthRepository
        let showerRemoteDataSource = ShowerRemoteDataSource(
            sessionHolder: showerAuthSessionHolder,
            tokenRefresher: showerAuthRepository
        )
        let showerLiveStateStore = ShowerLiveStateStore()
        let showerLiveDataSource = ShowerLiveDataSource(
            stateStore: showerLiveStateStore,
            remoteDataSource: showerRemoteDataSource,
            sessionHolder: showerAuthSessionHolder
        )
        let showerRepository = ShowerRepositoryImpl(
            localDataSource: showerLocalDataSource,
            liveStateStore: showerLiveStateStore,
            remoteDataSource: showerRemoteDataSource,
            liveDataSource: showerLiveDataSource
        )
        self.showerRepository = showerRepository
        let showerMessageBus = ShowerHomeMessageBus()
        let showerRefreshCoordinator = ShowerStatusRefreshCoordinator(
            repository: showerRepository,
            networkWatcher: NetworkWatcher.shared
        )
        let showerCommandCoordinator = ShowerSessionCommandCoordinator(
            repository: showerRepository,
            authRepository: showerAuthRepository,
            messageBus: showerMessageBus
        )
        self.showerStatusCardViewModel = ShowerStatusCardViewModel(
            repository: showerRepository,
            commandCoordinator: showerCommandCoordinator,
            messageBus: showerMessageBus,
            refreshCoordinator: showerRefreshCoordinator
        )
        self.showerSettingsViewModel = ShowerSettingsViewModel(
            repository: showerRepository,
            authRepository: showerAuthRepository
        )
        let showerForegroundWatcher = ShowerAppForegroundWatcher(
            repository: showerRepository,
            networkWatcher: NetworkWatcher.shared
        )
        self.showerForegroundWatcher = showerForegroundWatcher
        showerForegroundWatcher.start()
    }
}