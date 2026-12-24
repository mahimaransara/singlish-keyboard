import SwiftUI

/// A drawn landscape for the part of the day: the sun or moon rises, then clouds, birds, stars and
/// palm leaves move gently. It is all shapes, so it needs no pictures and almost no memory.
struct SkyView: View {
    let part: DayPart
    @State private var start = Date()
    @Environment(\.scenePhase) private var phase

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30, paused: !canAnimate() || phase != .active)) { time in
            Canvas(opaque: true) { g, size in
                Painter(part: part, w: size.width, h: size.height, t: canAnimate() ? time.date.timeIntervalSince(start) : 60).draw(&g)
            }
        }
        .accessibilityHidden(true)
    }

    private struct Painter {
        let part: DayPart
        let w, h: CGFloat
        let t: Double

        /// top, middle, bottom, hills, light
        private var c: [UInt32] {
            switch part {
            case .morning: return [0x2D6FA8, 0xF2A65A, 0xFFDDA6, 0x1F5C4A, 0xFFF0C2]
            case .afternoon: return [0x0F6FB5, 0x4BAAD9, 0xC6E9F2, 0x1D6B45, 0xFFF6D0]
            case .evening: return [0x3A1E5C, 0xC2475A, 0xFFA94D, 0x2A1B3D, 0xFFD08A]
            case .night: return [0x050B1F, 0x14264F, 0x2F4A7A, 0x070F22, 0xF4F1DE]
            }
        }

        private func paint(_ rgb: UInt32, _ alpha: Double = 1) -> Color {
            Color(UIColor(argb: rgb | 0xFF00_0000)).opacity(min(1, max(0, alpha)))
        }

        private func circle(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat) -> Path { Path(ellipseIn: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)) }

        func draw(_ g: inout GraphicsContext) {
            let c = self.c
            g.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .linearGradient(
                Gradient(stops: [.init(color: paint(c[0]), location: 0), .init(color: paint(c[1]), location: 0.62), .init(color: paint(c[2]), location: 1)]),
                startPoint: .zero, endPoint: CGPoint(x: 0, y: h * 0.9)))
            if part == .night { stars(&g) }

            // Rises into place in the first seconds, slowing down at the end.
            let rise = CGFloat(1 - pow(1 - min(t / 2.2, 1), 3))
            let high = h * (part == .morning ? 0.52 : part == .evening ? 0.55 : h > w ? 0.34 : 0.2) // below the words on a full page
            let from = h * (part == .evening ? 0.36 : 0.8)
            let r = min(w, h) * 0.11, x = w * 0.76, y = from + (high - from) * rise
            let glow = r * 4 * (1 + 0.05 * CGFloat(sin(t * 1.3)))
            g.fill(circle(x, y, glow), with: .radialGradient(
                Gradient(stops: [.init(color: paint(c[4], 0.56), location: 0.2), .init(color: paint(c[4], 0.19), location: 0.5), .init(color: paint(c[4], 0), location: 1)]),
                center: CGPoint(x: x, y: y), startRadius: 0, endRadius: glow))
            g.fill(circle(x, y, r), with: .color(paint(c[4])))
            if part == .night {
                for (dx, dy, s) in [(-0.35, -0.25, 0.22), (0.3, 0.2, 0.3), (-0.2, 0.5, 0.15)] as [(CGFloat, CGFloat, CGFloat)] {
                    g.fill(circle(x + r * dx, y + r * dy, r * s), with: .color(paint(0x304A7A, 0.13)))
                }
            }
            for i in 0..<4 { cloud(&g, i) }
            if part != .night { for i in 0..<5 { bird(&g, i) } }
            for i in 0..<3 {
                let mixed = Palette.blend(c[3], c[2], 0.45 - 0.225 * Double(i))
                g.fill(hill(CGFloat(i)), with: .color(paint(mixed)))
            }
            palm(&g, w * 0.13, h * 0.34, t, 1)
            palm(&g, w * 0.25, h * 0.24, t + 1.7, -0.6)
            if part == .night { fireflies(&g) }
        }

        private func hill(_ i: CGFloat) -> Path {
            let base = h * (0.72 + 0.09 * i), wave = h * (0.05 - 0.008 * i)
            var p = Path()
            p.move(to: CGPoint(x: 0, y: h))
            for x in stride(from: 0, through: w + 8, by: 8) {
                let at: CGFloat = x / w
                let big: CGFloat = sin(at * (4 + i * 1.7) + i * 2.1)
                let small: CGFloat = sin(at * 11 + i)
                p.addLine(to: CGPoint(x: x, y: base + wave * big + wave * 0.4 * small))
            }
            p.addLine(to: CGPoint(x: w + 8, y: h))
            p.closeSubpath()
            return p
        }

        private func stars(_ g: inout GraphicsContext) {
            for i in 0..<46 {
                let x = w * CGFloat((i * 73 + 19) % 100) / 100, y = h * 0.62 * CGFloat((i * 41 + 7) % 97) / 97
                let shine = 0.47 + 0.43 * sin(t * (0.8 + Double(i % 5) * 0.25) + Double(i))
                g.fill(circle(x, y, 0.7 + CGFloat(i % 3) * 0.45), with: .color(.white.opacity(shine)))
            }
            // A shooting star now and then.
            let p = t.truncatingRemainder(dividingBy: 7)
            guard (3...3.7).contains(p) else { return }
            let q = CGFloat((p - 3) / 0.7), x = w * (0.15 + 0.4 * q), y = h * (0.1 + 0.14 * q)
            var line = Path()
            line.move(to: CGPoint(x: x - w * 0.1, y: y - h * 0.035))
            line.addLine(to: CGPoint(x: x, y: y))
            g.stroke(line, with: .color(.white.opacity(Double(1 - q) * 0.86)), style: StrokeStyle(lineWidth: 1.6, lineCap: .round))
        }

        private func cloud(_ g: inout GraphicsContext, _ i: Int) {
            let n = CGFloat(i), size = 26 + 8 * CGFloat(i % 3), span = w + size * 6
            let along: CGFloat = w * (0.1 + 0.31 * n) + CGFloat(t) * (5 + 2 * n)
            let x: CGFloat = along.truncatingRemainder(dividingBy: span) - size * 3
            let y = h * (0.12 + 0.1 * CGFloat((i * 2) % 4))
            // One shape per cloud, drawn in its own layer, so the parts do not show where they overlap.
            var pale = g
            pale.opacity = part == .night ? 0.09 : part == .evening ? 0.18 : 0.51
            pale.drawLayer { layer in
                let white = GraphicsContext.Shading.color(.white)
                layer.fill(circle(x, y, size * 0.6), with: white)
                layer.fill(circle(x + size * 0.8, y - size * 0.3, size * 0.75), with: white)
                layer.fill(circle(x + size * 1.7, y, size * 0.55), with: white)
                layer.fill(Path(CGRect(x: x, y: y, width: size * 1.7, height: size * 0.55)), with: white)
            }
        }

        private func bird(_ g: inout GraphicsContext, _ i: Int) {
            let n = CGFloat(i)
            let along: CGFloat = w * 1.7 + CGFloat(t) * 22 - CGFloat(i % 3) * 20 + n * 9
            let x: CGFloat = along.truncatingRemainder(dividingBy: w * 1.5) - w * 0.2
            let bob = CGFloat(sin(t + Double(i))), beat = CGFloat(sin(t * 7 + Double(i) * 1.3))
            let y: CGFloat = h * 0.34 + CGFloat(i * 13 % 37) + 5 * bob
            let wing: CGFloat = 6 + CGFloat(i % 2) * 2
            let flap: CGFloat = wing * 0.7 * beat
            var p = Path()
            p.move(to: CGPoint(x: x - wing, y: y - flap))
            p.addQuadCurve(to: CGPoint(x: x, y: y), control: CGPoint(x: x - wing * 0.4, y: y - flap * 0.5 - 2))
            p.addQuadCurve(to: CGPoint(x: x + wing, y: y - flap), control: CGPoint(x: x + wing * 0.4, y: y - flap * 0.5 - 2))
            g.stroke(p, with: .color(paint(c[3], 0.78)), style: StrokeStyle(lineWidth: 1.7, lineCap: .round))
        }

        private func palm(_ g: inout GraphicsContext, _ x: CGFloat, _ tall: CGFloat, _ t: Double, _ lean: CGFloat) {
            let top = CGPoint(x: x + lean * tall * 0.18 + 3 * CGFloat(sin(t * 0.9)), y: h * 0.93 - tall)
            let ink = GraphicsContext.Shading.color(paint(c[3]))
            var trunk = Path()
            trunk.move(to: CGPoint(x: x, y: h))
            trunk.addQuadCurve(to: top, control: CGPoint(x: x - lean * tall * 0.05, y: h * 0.93 - tall * 0.5))
            g.stroke(trunk, with: ink, style: StrokeStyle(lineWidth: tall * 0.032, lineCap: .round))
            for i in 0..<8 {
                // Four leaves on each side, from hanging to nearly upright.
                let stir = CGFloat(sin(t * 1.4 + Double(i)))
                let up: CGFloat = 0.42 * CGFloat(i / 2) - 0.12 + 0.04 * stir
                let a: CGFloat = i % 2 == 0 ? -up : up - CGFloat.pi
                let reach = tall * 0.36
                let end = CGPoint(x: top.x + reach * cos(a), y: top.y + reach * sin(a) * 0.55 + reach * 0.42)
                let mid = CGPoint(x: top.x + reach * 0.55 * cos(a), y: top.y + reach * 0.8 * sin(a))
                var leaf = Path()
                leaf.move(to: top)
                leaf.addQuadCurve(to: end, control: CGPoint(x: mid.x, y: mid.y - reach * 0.06))
                leaf.addQuadCurve(to: top, control: CGPoint(x: mid.x, y: mid.y + reach * 0.16))
                g.fill(leaf, with: ink)
            }
        }

        private func fireflies(_ g: inout GraphicsContext) {
            for i in 0..<9 {
                let n = Double(i)
                let dx = CGFloat(sin(t * 0.6 + n * 2)), dy = CGFloat(cos(t * 0.8 + n))
                let x: CGFloat = w * CGFloat((i * 29 + 11) % 100) / 100 + 14 * dx
                let y: CGFloat = h * (0.78 + 0.02 * CGFloat(i % 8)) + 8 * dy
                g.fill(circle(x, y, 1.8), with: .color(paint(0xFFE27A, 0.43 + 0.43 * sin(t * 1.8 + n * 1.7))))
            }
        }
    }
}
