import Foundation
import SwiftUI

/// 喷头圆环：有进度时使用系统 Gauge，不确定状态使用系统 ProgressView。
struct ShowerDoorProgressRing: View {
    let doorNo: Int
    let stateColor: Color
    let progress: Double
    let isMine: Bool
    let waterStroke: Bool
    let showIndeterminate: Bool
    let doorNumberColor: Color
    let clickEnabled: Bool
    let contentDescription: String
    let onClick: () -> Void
    let onLongClick: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private static let hostSize: CGFloat = 40
    private static let outerStrokeWidth: CGFloat = 1
    private static let waterStrokeColor = Color(
        .sRGB,
        red: 168.0 / 255.0,
        green: 85.0 / 255.0,
        blue: 247.0 / 255.0,
        opacity: 1
    )

    var body: some View {
        ZStack {
            Circle()
                .fill(
                    RadialGradient(
                        colors: [
                            stateColor.opacity(0.5),
                            stateColor.opacity(0.7),
                        ],
                        center: .center,
                        startRadius: 0,
                        endRadius: 15
                    )
                )
                .padding(5)
            if showIndeterminate {
                ProgressView()
                    .controlSize(.large)
                    .tint(stateColor)
                Text("\(doorNo)")
                    .font(FlashTypography.labelSmall)
                    .foregroundStyle(doorNumberColor)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .allowsHitTesting(false)
            } else {
                Gauge(value: min(max(progress, 0), 1), in: 0...1) {
                    EmptyView()
                } currentValueLabel: {
                    Text("\(doorNo)")
                        .font(FlashTypography.titleMedium)
                        .foregroundStyle(doorNumberColor)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                        .multilineTextAlignment(.center)
                        .allowsHitTesting(false)
                }
                .gaugeStyle(.accessoryCircularCapacity)
                .tint(stateColor)
                .animation(
                    reduceMotion ? nil : .easeInOut(duration: 0.25),
                    value: progress
                )
            }
            if isMine || waterStroke {
                Circle()
                    .strokeBorder(
                        (isMine ? FlashColors.error : Self.waterStrokeColor).opacity(0.7),
                        lineWidth: Self.outerStrokeWidth
                    )
            }
        }
        .frame(width: Self.hostSize, height: Self.hostSize)
        .contentShape(Circle())
        .gesture(
            LongPressGesture(minimumDuration: 0.5)
                .onEnded { _ in
                    if clickEnabled {
                        onLongClick()
                    }
                }
                .exclusively(
                    before: TapGesture().onEnded {
                        if clickEnabled {
                            onClick()
                        }
                    }
                )
        )
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(contentDescription)
        .accessibilityAddTraits(clickEnabled ? .isButton : AccessibilityTraits())
        .accessibilityAction {
            if clickEnabled {
                onClick()
            }
        }
        .accessibilityAction(named: Text("水控开关")) {
            if clickEnabled {
                onLongClick()
            }
        }
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.25), value: isMine)
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.25), value: waterStroke)
    }
}