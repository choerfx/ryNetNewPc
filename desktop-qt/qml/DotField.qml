import QtQuick

Item {
    id: field

    property int phase: 0
    property real orbX: width / 2
    property real orbY: height * 0.36
    property real orbRadius: 90
    property real reveal: phase === 0 ? 0 : 1
    property real wave: 0
    property real clock: 0
    property color cool: Theme.primary
    property color warm: Theme.tertiary
    property color danger: Theme.error
    property real pointerX: -1000
    property real pointerY: -1000
    property real lens: 0

    Behavior on lens { NumberAnimation { duration: field.lens > 0 ? 120 : 260; easing.type: Easing.OutCubic } }

    Behavior on reveal {
        NumberAnimation {
            duration: field.phase === 0 ? 950 : 1500
            easing.type: Easing.OutCubic
        }
    }

    onPhaseChanged: {
        if (phase === 2) {
            wave = 0
            burst.restart()
        } else {
            burst.stop()
        }
        canvas.requestPaint()
    }

    Timer {
        id: frame
        interval: 33
        repeat: true
        running: field.visible && (field.reveal > 0.001 || field.lens > 0.001 || field.phase === 1 || field.phase === 2 || field.phase === 3)
        onTriggered: {
            field.clock += 0.033
            canvas.requestPaint()
        }
    }

    Timer {
        id: burst
        interval: 24
        repeat: true
        onTriggered: {
            field.wave = Math.min(1, field.wave + 0.024)
            canvas.requestPaint()
            if (field.wave >= 1)
                stop()
        }
    }

    MouseArea {
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.NoButton
        onPositionChanged: (mouse) => {
            field.pointerX = mouse.x
            field.pointerY = mouse.y
            field.lens = 1
        }
        onExited: field.lens = 0
    }

    Canvas {
        id: canvas
        anchors.fill: parent
        opacity: 0.92
        onWidthChanged: requestPaint()
        onHeightChanged: requestPaint()

        onPaint: {
            const ctx = getContext("2d")
            ctx.clearRect(0, 0, width, height)
            const step = 15
            const cols = Math.ceil(width / step)
            const rows = Math.ceil(height / step)
            const cx = field.orbX
            const cy = field.orbY
            const maxD = Math.sqrt(width * width + height * height)
            const waveFront = field.wave * maxD * 1.12

            // Soft halo follows the actual orb center, like the Android grain home.
            const halo = ctx.createRadialGradient(cx, cy, field.orbRadius * 0.35, cx, cy, field.orbRadius * 2.9)
            const haloColor = field.phase === 3 ? field.danger : field.cool
            const haloAlpha = field.phase === 1 ? 0.19 : field.phase === 2 ? 0.13 : field.phase === 3 ? 0.12 : 0.035
            halo.addColorStop(0, Qt.rgba(haloColor.r, haloColor.g, haloColor.b, haloAlpha))
            halo.addColorStop(1, Qt.rgba(haloColor.r, haloColor.g, haloColor.b, 0))
            ctx.fillStyle = halo
            ctx.fillRect(0, 0, width, height)

            for (let row = 0; row < rows; row++) {
                const y = (row + 0.5) * step
                const vertical = (y - height * 0.12) / (height * 0.82)
                if (vertical < 0 || vertical > 1)
                    continue
                const edge = 0.78 + 0.10 * Math.sin(row * 0.19) + 0.06 * Math.sin(row * 0.47)
                for (let col = 0; col < cols; col++) {
                    const x = (col + 0.5) * step
                    const u = x / Math.max(1, width)
                    const depth = 1 - vertical / edge
                    if (depth <= 0)
                        continue
                    const seed = (Math.sin(col * 127.1 + row * 311.7) * 43758.5453) % 1
                    const noise = Math.abs(seed)
                    const distance = Math.hypot(x - cx, y - cy)
                    const appear = Math.max(0, Math.min(1, (field.reveal * 1.7 - vertical * 1.2 - noise * 0.25) / 0.45))
                    if (appear <= 0)
                        continue

                    let px = x
                    let py = y
                    let radius = step * 0.34 * (0.3 + 0.7 * depth) * appear
                    let alpha = (0.16 + 0.42 * depth) * appear
                    const pointerDistance = Math.hypot(x - field.pointerX, y - field.pointerY)
                    if (field.lens > 0.001 && pointerDistance < 112) {
                        const near = 1 - pointerDistance / 112
                        const focus = near * near * (3 - 2 * near) * field.lens
                        px += (x - field.pointerX) * 0.2 * focus
                        py += (y - field.pointerY) * 0.2 * focus
                        radius *= 1 + 0.34 * focus
                        alpha = Math.min(0.92, alpha + 0.24 * focus)
                    }
                    if (field.phase === 1) {
                        const pull = 0.13 + 0.06 * Math.sin(field.clock * 2.4 + distance * 0.012)
                        px += (cx - x) * pull
                        py += (cy - y) * pull
                        radius *= 1.15
                        alpha = Math.min(0.8, alpha + 0.12)
                    } else if (field.phase === 2) {
                        const band = Math.exp(-Math.pow((distance - waveFront) / 34, 2))
                        const breathe = 1 + 0.12 * Math.sin(field.clock * 1.25 + vertical * 6 - u * 3)
                        radius *= breathe + band * 0.38
                        alpha = Math.min(0.82, alpha + band * 0.2)
                        if (field.wave < 1)
                            alpha *= 0.82 + 0.18 * field.wave
                    } else if (field.phase === 3) {
                        const pulse = 0.5 + 0.5 * Math.sin(field.clock * 5.2 + distance * 0.018)
                        const drift = 0.018 + pulse * 0.018
                        px += (x - cx) * drift
                        py += (y - cy) * drift
                        radius *= 0.82 + pulse * 0.2
                        alpha *= 0.55 + pulse * 0.25
                    } else {
                        const disperse = Math.min(1, field.clock * 0.7)
                        px += (x - cx) * 0.025 * disperse
                        py += (y - cy) * 0.025 * disperse
                    }

                    if (distance < field.orbRadius * 1.08)
                        alpha *= 0.12
                    if (radius < 0.35 || alpha < 0.015)
                        continue

                    const hue = Math.sin(u * Math.PI)
                    const tint = field.phase === 3 ? field.danger : field.cool
                    const blend = field.phase === 2 ? field.warm : tint
                    const mix = field.phase === 2 ? 0.18 + 0.22 * hue : 0.08 + 0.12 * hue
                    ctx.beginPath()
                    ctx.fillStyle = Qt.rgba(
                        tint.r * (1 - mix) + blend.r * mix,
                        tint.g * (1 - mix) + blend.g * mix,
                        tint.b * (1 - mix) + blend.b * mix,
                        alpha
                    )
                    ctx.arc(px, py, Math.min(step * 0.48, radius), 0, Math.PI * 2)
                    ctx.fill()
                }
            }
        }
    }
}
