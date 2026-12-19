import XCTest
@testable import Flash

final class XinghuoLocalDataSourceTests: XCTestCase {
    private var suiteName = ""
    private var preferences: FlashPreferences!
    private var holder: XinghuoSessionHolder!
    private var local: XinghuoLocalDataSource!

    override func setUp() {
        super.setUp()
        suiteName = "XinghuoLocalDataSourceTests-\(UUID().uuidString)"
        preferences = makeTestPreferences(suiteName)
        holder = XinghuoSessionHolder()
        local = XinghuoLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: XinghuoPassThroughCipher()
        )
    }

    override func tearDown() {
        UserDefaults(suiteName: suiteName)?.removePersistentDomain(forName: suiteName)
        super.tearDown()
    }

    func testHydrateEmptyPublishesLoggedOutAndWritesNothing() async {
        local.hydrate()
        let hydrated = await holder.awaitHydration(timeoutMs: 0)
        XCTAssertTrue(hydrated)
        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertFalse(local.settings.session.isLoggedIn)
        XCTAssertFalse(local.settings.enabled)
        XCTAssertNil(preferences.string(forKey: XinghuoPreferenceKeys.account))
        XCTAssertNil(preferences.string(forKey: XinghuoPreferenceKeys.password))
        XCTAssertNil(preferences.string(forKey: XinghuoPreferenceKeys.token))
    }

    func testHydrateDecodesEncryptedSessionAndEnabled() {
        preferences.set(true, forKey: XinghuoPreferenceKeys.enabled)
        preferences.set("enc:a1", forKey: XinghuoPreferenceKeys.account)
        preferences.set("enc:pw", forKey: XinghuoPreferenceKeys.password)
        preferences.set("enc:tk-1", forKey: XinghuoPreferenceKeys.token)
        local.hydrate()
        XCTAssertTrue(local.settings.enabled)
        XCTAssertEqual(local.settings.session, XinghuoSession(token: "tk-1", account: "a1"))
        XCTAssertEqual(holder.session, XinghuoSession(token: "tk-1", account: "a1"))
        XCTAssertEqual(local.storedCredentials()?.account, "a1")
        XCTAssertEqual(local.storedCredentials()?.password, "pw")
    }

    func testHydrateCorruptCiphertextClearsCredentialsAndKeepsEnabled() {
        preferences.set(true, forKey: XinghuoPreferenceKeys.enabled)
        preferences.set("not-a-cipher", forKey: XinghuoPreferenceKeys.account)
        preferences.set("enc:pw", forKey: XinghuoPreferenceKeys.password)
        preferences.set("enc:tk-1", forKey: XinghuoPreferenceKeys.token)
        local.hydrate()
        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertFalse(local.settings.session.isLoggedIn)
        XCTAssertTrue(local.settings.enabled)
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.account), "")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.password), "")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.token), "")
        XCTAssertNil(local.storedCredentials())
    }

    func testHydrateKeychainUnavailableKeepsStoredCredentialsAndLogsOutInMemory() {
        preferences.set(true, forKey: XinghuoPreferenceKeys.enabled)
        preferences.set("enc:a1", forKey: XinghuoPreferenceKeys.account)
        preferences.set("enc:pw", forKey: XinghuoPreferenceKeys.password)
        preferences.set("enc:tk-1", forKey: XinghuoPreferenceKeys.token)
        let unavailable = XinghuoLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: KeychainUnavailableCipher()
        )

        unavailable.hydrate()

        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertFalse(unavailable.settings.session.isLoggedIn)
        XCTAssertTrue(unavailable.settings.enabled)
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.account), "enc:a1")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.password), "enc:pw")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.token), "enc:tk-1")
    }

    func testSaveLoginEncryptsFieldsAndPublishesSession() throws {
        local.hydrate()
        try local.saveLogin(session: XinghuoSession(token: "tk-1", account: "a1"), password: "pw")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.account), "enc:a1")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.password), "enc:pw")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.token), "enc:tk-1")
        XCTAssertEqual(holder.session, XinghuoSession(token: "tk-1", account: "a1"))
        XCTAssertEqual(local.settings.session, XinghuoSession(token: "tk-1", account: "a1"))
    }

    func testClearAuthClearsFieldsAndKeepsEnabled() throws {
        local.hydrate()
        local.saveEnabled(true)
        try local.saveLogin(session: XinghuoSession(token: "tk-1", account: "a1"), password: "pw")
        try local.clearAuth()
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.account), "")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.password), "")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.token), "")
        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertTrue(local.settings.enabled)
        XCTAssertNil(local.storedCredentials())
    }

    func testSaveEnabledPersistsPlainBool() {
        local.hydrate()
        local.saveEnabled(true)
        XCTAssertTrue(preferences.bool(forKey: XinghuoPreferenceKeys.enabled))
        XCTAssertTrue(local.settings.enabled)
        XCTAssertFalse(local.settings.session.isLoggedIn)
    }

    func testStoredCredentialsNilWhenPasswordFieldBlank() throws {
        local.hydrate()
        try local.saveLogin(session: XinghuoSession(token: "tk-1", account: "a1"), password: "  ")
        XCTAssertNil(local.storedCredentials())
    }
}