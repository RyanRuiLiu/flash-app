import Foundation
import SwiftUI

/// 喷头进度环：38pt 进度可视 + 40pt 宿主、4pt 环、环外 1pt 描边（红=我们的会话；紫=水控授权）。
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

    private static let visualSize: CGFloat = 38
    private static let strokeWidth: CGFloat = 4
    private static let hostSize: CGFloat = 40
    private static let outerStrokeWidth: CGFloat = 1
    private static let diskCenterRelativeAlpha: Double = 0.5
    private static let diskEdgeRelativeAlpha: Double = 0.7
    private static let trackRelativeAlpha: Double = 0.7
    private static let outerStrokeColorAlpha: Double = 0.7
    private static let indeterminateRotationSeconds: Double = 0.7
    private static let arcStartDegrees: Double = -90
    private static let indeterminateSweepDegrees: Double = 90
    private static let fullCircleDegrees: Double = 360
    private static let waterStrokeColor = Color(
        .sRGB,
        red: 168.0 / 255.0,
        green: 85.0 / 255.0,
        blue: 247.0 / 255.0,
        opacity: 1
    )

    var body: some View {
        ZStack {
            if showIndeterminate {
                TimelineView(.animation(minimumInterval: nil)) { context in
                    let seconds = context.date.timeIntervalSinceReferenceDate
                        .truncatingRemainder(dividingBy: Self.indeterminateRotationSeconds)
                    let rotation = (seconds / Self.indeterminateRotationSeconds) * Self.fullCircleDegrees
                    ringCanvas(rotationDegrees: rotation)
                }
            } else {
                ringCanvas(rotationDegrees: 0)
            }
            Text("\(doorNo)")
                .font(FlashTypography.titleMedium)
                .foregroundStyle(doorNumberColor)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .multilineTextAlignment(.center)
                .allowsHitTesting(false)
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
        .animation(.easeInOut(duration: 0.25), value: isMine)
        .animation(.easeInOut(duration: 0.25), value: waterStroke)
    }

    private func ringCanvas(rotationDegrees: Double) -> some View {
        Canvas { canvasContext, size in
            draw(canvasContext: &canvasContext, size: size, rotationDegrees: rotationDegrees)
        }
    }

    private func draw(canvasContext: inout GraphicsContext, size: CGSize, rotationDegrees: Double) {
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let visualPx = max(min(Self.visualSize, min(size.width, size.height)), 0)
        let strokeRadius = max(visualPx / 2 - Self.strokeWidth / 2, 0)
        let diskRadius = max(visualPx / 2 - Self.strokeWidth, 0)
        let outerRadius = max(visualPx / 2 + Self.outerStrokeWidth / 2, 0)

        // 底盘：径向渐变，中心 0.5、边缘 0.7 相对透明度。
        let diskRect = CGRect(
            x: center.x - diskRadius,
            y: center.y - diskRadius,
            width: diskRadius * 2,
            height: diskRadius * 2
        )
        canvasContext.fill(
            Path(ellipseIn: diskRect),
            with: .radialGradient(
                Gradient(colors: [
                    stateColor.opacity(Self.diskCenterRelativeAlpha),
                    stateColor.opacity(Self.diskEdgeRelativeAlpha),
                ]),
                center: center,
                startRadius: 0,
                endRadius: max(diskRadius, 1)
            )
        )

        // 轨环：整圈 0.7 相对透明度。
        let trackRect = CGRect(
            x: center.x - strokeRadius,
            y: center.y - strokeRadius,
            width: strokeRadius * 2,
            height: strokeRadius * 2
        )
        canvasContext.stroke(
            Path(ellipseIn: trackRect),
            with: .color(stateColor.opacity(Self.trackRelativeAlpha)),
            style: StrokeStyle(lineWidth: Self.strokeWidth, lineCap: .round)
        )

        // 外层描边：红（我们的会话）优先于紫（水控授权）。
        if isMine {
            drawOuterStroke(canvasContext: &canvasContext, center: center, radius: outerRadius, color: FlashColors.error)
        } else if waterStroke {
            drawOuterStroke(canvasContext: &canvasContext, center: center, radius: outerRadius, color: Self.waterStrokeColor)
        }

        // 进度弧 / 进行中不确定弧。
        if showIndeterminate {
            let start = Self.arcStartDegrees + rotationDegrees
            drawArc(
                canvasContext: &canvasContext,
                center: center,
                radius: strokeRadius,
                startDegrees: start,
                sweepDegrees: Self.indeterminateSweepDegrees,
                color: stateColor,
                lineWidth: Self.strokeWidth
            )
        } else {
            let sweep = min(max(progress, 0), 1) * Self.fullCircleDegrees
            if sweep > 0 {
                drawArc(
                    canvasContext: &canvasContext,
                    center: center,
                    radius: strokeRadius,
                    startDegrees: Self.arcStartDegrees,
                    sweepDegrees: sweep,
                    color: stateColor,
                    lineWidth: Self.strokeWidth
                )
            }
        }
    }

    private func drawOuterStroke(
        canvasContext: inout GraphicsContext,
        center: CGPoint,
        radius: CGFloat,
        color: Color
    ) {
        let rect = CGRect(
            x: center.x - radius,
            y: center.y - radius,
            width: radius * 2,
            height: radius * 2
        )
        canvasContext.stroke(
            Path(ellipseIn: rect),
            with: .color(color.opacity(Self.outerStrokeColorAlpha)),
            style: StrokeStyle(lineWidth: Self.outerStrokeWidth, lineCap: .round)
        )
    }

    private func drawArc(
        canvasContext: inout GraphicsContext,
        center: CGPoint,
        radius: CGFloat,
        startDegrees: Double,
        sweepDegrees: Double,
        color: Color,
        lineWidth: CGFloat
    ) {
        var path = Path()
        path.addArc(
            center: center,
            radius: radius,
            startAngle: .degrees(startDegrees),
            endAngle: .degrees(startDegrees + sweepDegrees),
            clockwise: false
        )
        canvasContext.stroke(
            path,
            with: .color(color),
            style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
        )
    }
}