import XCTest
@testable import Flash

/// 卧室 PKCE 与接口常量回归测试：RFC 7636 附录 B 向量、字符集与端点常量。
final class ShowerPkceTests: XCTestCase {
    func testChallenge_matchesRfc7636AppendixBVector() {
        let verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        XCTAssertEqual(
            ShowerPkce.challenge(verifier),
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        )
    }

    func testCodeVerifier_isUrlSafeAndLongEnough() {
        let verifier = ShowerPkce.newCodeVerifier()
        XCTAssertGreaterThanOrEqual(verifier.count, 43)
        XCTAssertEqual(verifier.count, 43)
        let allowed = Set("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_")
        XCTAssertTrue(verifier.allSatisfy { allowed.contains($0) })
        XCTAssertNotEqual(verifier, ShowerPkce.newCodeVerifier())
    }

    func testState_isRandom() {
        let first = ShowerPkce.newState()
        let second = ShowerPkce.newState()
        XCTAssertFalse(first.isEmpty)
        XCTAssertNotEqual(first, second)
    }

    func testAuthConfig_matchesAccountCenterConstants() {
        XCTAssertEqual(ShowerAuthConfig.issuerID, "https://auth.ryanliu.cn")
        XCTAssertEqual(ShowerAuthConfig.issuer, "https://auth.ryanliu.cn/")
        XCTAssertEqual(ShowerAuthConfig.clientId, "8eff473bdb7b6de0d59f")
        XCTAssertEqual(ShowerAuthConfig.callbackScheme, "com.ryanliu.flash")
        XCTAssertEqual(ShowerAuthConfig.callbackPath, "/oauth2redirect")
        XCTAssertEqual(ShowerAuthConfig.redirectURI, "com.ryanliu.flash:/oauth2redirect")
        XCTAssertEqual(ShowerAuthConfig.scope, "openid profile")
        XCTAssertEqual(ShowerAuthConfig.resource, "https://ntu-shower.ryanliu.cn")
        XCTAssertEqual(ShowerAuthConfig.pathAuthorize, "login/oauth/authorize")
        XCTAssertEqual(ShowerAuthConfig.pathToken, "api/login/oauth/access_token")
        XCTAssertEqual(ShowerAuthConfig.pathRevoke, "api/login/oauth/revoke")
        XCTAssertEqual(ShowerAuthConfig.pathMe, "api/v1/auth/me")
    }

    func testRedirectUri_acceptsOnlyCanonicalPrivateUseAddress() throws {
        XCTAssertTrue(
            ShowerAuthConfig.matchesRedirectUri(
                try XCTUnwrap(URL(string: "com.ryanliu.flash:/oauth2redirect?code=code-1"))
            )
        )
        XCTAssertFalse(
            ShowerAuthConfig.matchesRedirectUri(
                try XCTUnwrap(URL(string: "com.ryanliu.flash://oauth2redirect?code=code-1"))
            )
        )
        XCTAssertFalse(
            ShowerAuthConfig.matchesRedirectUri(
                try XCTUnwrap(URL(string: "com.ryanliu.flash:/other/path?code=code-1"))
            )
        )
        XCTAssertFalse(
            ShowerAuthConfig.matchesRedirectUri(
                try XCTUnwrap(URL(string: "https://oauth2redirect?code=code-1"))
            )
        )
        XCTAssertFalse(
            ShowerAuthConfig.matchesRedirectUri(
                try XCTUnwrap(URL(string: "com.ryanliu.flash:/oauth2redirect#fragment"))
            )
        )
    }

    func testApiConfig_matchesShowerServiceEndpoints() {
        XCTAssertEqual(ShowerApiConfig.httpsBase, "https://ntu-shower.ryanliu.cn/")
        XCTAssertEqual(ShowerApiConfig.deviceId, "1c94310a536777d6")
        XCTAssertEqual(
            ShowerApiConfig.wssURL.absoluteString,
            "wss://ntu-shower.ryanliu.cn/api/v1/stream?device_id=1c94310a536777d6"
        )
        XCTAssertEqual(ShowerApiConfig.pathAssign, "api/v1/devices/1c94310a536777d6/assign")
        XCTAssertEqual(ShowerApiConfig.pathSettle, "api/v1/devices/1c94310a536777d6/settle")
        XCTAssertEqual(ShowerApiConfig.pathRelease, "api/v1/devices/1c94310a536777d6/release")
        XCTAssertEqual(ShowerApiConfig.pathWaterOpen, "api/v1/devices/1c94310a536777d6/water/open")
        XCTAssertEqual(ShowerApiConfig.pathWaterClose, "api/v1/devices/1c94310a536777d6/water/close")
        XCTAssertEqual(ShowerApiConfig.pathWaterStatus, "api/v1/devices/1c94310a536777d6/water")
        XCTAssertEqual(ShowerApiConfig.pathHold, "api/v1/devices/1c94310a536777d6/hold")
        XCTAssertEqual(ShowerApiConfig.pathHoldResume, "api/v1/devices/1c94310a536777d6/resume")
        XCTAssertEqual(ShowerApiConfig.pathDevices, "api/v1/devices")
        XCTAssertEqual(
            ShowerApiConfig.pathDoors,
            "api/v1/doors?device_id=1c94310a536777d6"
        )
        XCTAssertEqual(ShowerApiConfig.networkFailureMessage, "网络异常，请稍后重试")
        XCTAssertEqual(showerCommandOkMessage, "操作成功")
        XCTAssertEqual(ShowerPreferenceKeys.pairs, "pairs")
        XCTAssertEqual(ShowerPreferenceKeys.authSession, "auth_session")
    }
}