import XCTest
@testable import Flash

/// 浴室本地数据源回归：加密持久化、水合与损坏清理。
final class ShowerLocalDataSourceTests: XCTestCase {
    private func makePreferences() -> FlashPreferences {
        makeTestPreferences("ShowerLocalTests.\(UUID().uuidString)")
    }

    // MARK: - 账号会话

    func testSaveSession_persistsAndHydrates() throws {
        let preferences = makePreferences()
        let holder = ShowerAuthSessionHolder()
        let cipher = ShowerTestPassThroughCipher()
        let source = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: cipher
        )
        let session = ShowerAuthSession(
            accessToken: "access-1",
            refreshToken: "refresh-1",
            subject: "subject-1",
            username: "ryan",
            name: "Ryan"
        )

        try source.saveSession(session)

        XCTAssertEqual(holder.session, session)
        XCTAssertEqual(source.session.value, session)
        let raw = preferences.string(forKey: ShowerPreferenceKeys.authSession) ?? ""
        XCTAssertFalse(raw.isEmpty)
        XCTAssertTrue(raw.hasPrefix("pt:"))
        XCTAssertGreaterThan(cipher.encryptCalls, 0)

        let hydratedHolder = ShowerAuthSessionHolder()
        let hydratedSource = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: hydratedHolder,
            secretCipher: cipher
        )
        hydratedSource.hydrate()
        XCTAssertEqual(hydratedHolder.session, session)
        XCTAssertEqual(hydratedSource.session.value, session)
        XCTAssertTrue(hydratedHolder.isHydrated())
    }

    func testCorruptSession_clearsLocalSession() {
        let preferences = makePreferences()
        preferences.set("not-a-session", forKey: ShowerPreferenceKeys.authSession)
        let holder = ShowerAuthSessionHolder()
        let source = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: ShowerTestPassThroughCipher()
        )

        source.hydrate()

        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertNil(preferences.string(forKey: ShowerPreferenceKeys.authSession))
        XCTAssertTrue(holder.isHydrated())
    }

    func testKeychainUnavailable_keepsStoredSessionAndCredentials() throws {
        let preferences = makePreferences()
        let authHolder = ShowerAuthSessionHolder()
        let authSource = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: authHolder,
            secretCipher: ShowerTestPassThroughCipher()
        )
        let session = ShowerAuthSession(accessToken: "access-1", refreshToken: "refresh-1")
        try authSource.saveSession(session)
        let credentialsHolder = ShowerCredentialsHolder()
        let credentialsSource = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: credentialsHolder,
            secretCipher: ShowerTestPassThroughCipher()
        )
        try credentialsSource.saveCredentials(
            ShowerCredentials(pairs: [ShowerCredentialPair(studentId: "1001", password: "123456")])
        )
        let savedSessionRaw = preferences.string(forKey: ShowerPreferenceKeys.authSession)
        let savedPairsRaw = preferences.string(forKey: ShowerPreferenceKeys.pairs)
        let cipher = KeychainUnavailableCipher()
        let hydratedAuthHolder = ShowerAuthSessionHolder()
        let hydratedAuthSource = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: hydratedAuthHolder,
            secretCipher: cipher
        )
        let hydratedCredentialsHolder = ShowerCredentialsHolder()
        let hydratedCredentialsSource = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: hydratedCredentialsHolder,
            secretCipher: cipher
        )

        hydratedAuthSource.hydrate()
        hydratedCredentialsSource.hydrate()

        XCTAssertFalse(hydratedAuthHolder.session.isLoggedIn)
        XCTAssertTrue(hydratedCredentialsHolder.credentials.pairs.isEmpty)
        XCTAssertTrue(hydratedAuthHolder.isHydrated())
        XCTAssertTrue(hydratedCredentialsHolder.isHydrated())
        XCTAssertEqual(preferences.string(forKey: ShowerPreferenceKeys.authSession), savedSessionRaw)
        XCTAssertEqual(preferences.string(forKey: ShowerPreferenceKeys.pairs), savedPairsRaw)
    }

    func testStoredLoggedOutJson_isTreatedAsCorruptAndCleared() {
        let preferences = makePreferences()
        preferences.set(#"pt:{"access_token":"","refresh_token":""}"#, forKey: ShowerPreferenceKeys.authSession)
        let holder = ShowerAuthSessionHolder()
        let source = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: ShowerTestPassThroughCipher()
        )

        source.hydrate()

        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertNil(preferences.string(forKey: ShowerPreferenceKeys.authSession))
    }

    func testSaveSession_loggedOutInputClearsKey() throws {
        let preferences = makePreferences()
        let holder = ShowerAuthSessionHolder()
        let source = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: ShowerTestPassThroughCipher()
        )
        try source.saveSession(ShowerAuthSession(accessToken: "a", refreshToken: "r"))
        XCTAssertNotNil(preferences.string(forKey: ShowerPreferenceKeys.authSession))

        try source.saveSession(ShowerAuthSession(accessToken: "only-access"))

        XCTAssertNil(preferences.string(forKey: ShowerPreferenceKeys.authSession))
        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertFalse(source.session.value.isLoggedIn)
    }

    // MARK: - 账密组

    func testSaveCredentials_persistsAndHydrates() throws {
        let preferences = makePreferences()
        let holder = ShowerCredentialsHolder()
        let cipher = ShowerTestPassThroughCipher()
        let source = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: holder,
            secretCipher: cipher
        )
        let credentials = ShowerCredentials(
            pairs: [
                ShowerCredentialPair(studentId: "1001", password: "123456"),
                ShowerCredentialPair(studentId: "1002", password: "654321"),
            ]
        )

        try source.saveCredentials(credentials)

        XCTAssertEqual(holder.credentials, credentials)
        XCTAssertEqual(source.credentials.value, credentials)
        let raw = preferences.string(forKey: ShowerPreferenceKeys.pairs) ?? ""
        XCTAssertTrue(raw.hasPrefix("pt:"))

        let hydratedHolder = ShowerCredentialsHolder()
        let hydratedSource = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: hydratedHolder,
            secretCipher: cipher
        )
        hydratedSource.hydrate()
        XCTAssertEqual(hydratedHolder.credentials, credentials)
        XCTAssertEqual(hydratedSource.credentials.value, credentials)
        XCTAssertTrue(hydratedHolder.isHydrated())
    }

    func testCorruptCredentials_clearsLocalPairs() {
        let preferences = makePreferences()
        preferences.set("garbage", forKey: ShowerPreferenceKeys.pairs)
        let holder = ShowerCredentialsHolder()
        let source = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: holder,
            secretCipher: ShowerTestPassThroughCipher()
        )

        source.hydrate()

        XCTAssertTrue(holder.credentials.pairs.isEmpty)
        XCTAssertNil(preferences.string(forKey: ShowerPreferenceKeys.pairs))
        XCTAssertTrue(holder.isHydrated())
    }

    func testSaveEmptyCredentials_deletesKey() throws {
        let preferences = makePreferences()
        let holder = ShowerCredentialsHolder()
        let source = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: holder,
            secretCipher: ShowerTestPassThroughCipher()
        )
        try source.saveCredentials(
            ShowerCredentials(pairs: [ShowerCredentialPair(studentId: "1001", password: "123456")])
        )
        XCTAssertNotNil(preferences.string(forKey: ShowerPreferenceKeys.pairs))

        try source.saveCredentials(ShowerCredentials())

        XCTAssertNil(preferences.string(forKey: ShowerPreferenceKeys.pairs))
        XCTAssertTrue(holder.credentials.pairs.isEmpty)
        XCTAssertTrue(source.credentials.value.pairs.isEmpty)
    }

    func testHydrate_missingKey_publishesEmptyAndMarksHydrated() {
        let preferences = makePreferences()
        let holder = ShowerCredentialsHolder()
        let source = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: holder,
            secretCipher: ShowerTestPassThroughCipher()
        )
        source.hydrate()
        XCTAssertTrue(holder.credentials.pairs.isEmpty)
        XCTAssertTrue(holder.isHydrated())
        XCTAssertTrue(source.credentials.value.pairs.isEmpty)
    }
}