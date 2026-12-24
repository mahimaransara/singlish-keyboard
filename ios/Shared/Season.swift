import UIKit

/// Small falling shapes for the time of year.
enum Season {
    case avurudu, vesak, christmas

    static func now(_ date: Date = Date()) -> Season? {
        let c = Calendar(identifier: .gregorian).dateComponents([.month, .day], from: date)
        switch c.month {
        case 4: return (7...21).contains(c.day ?? 0) ? .avurudu : nil
        case 5: return .vesak
        case 12: return .christmas
        default: return nil
        }
    }
}

/// Plays the shapes once over the keyboard, then removes itself and costs nothing.
final class SeasonView: UIView {
    private let season: Season
    private var link: CADisplayLink?
    private var begun: CFTimeInterval = 0
    private var t = 0.0
    private static let count = 18
    private static let lanterns: [UInt32] = [0xE6F4B400, 0xE6E4572E, 0xE62E86AB, 0xE6F7F7F7]

    init(_ season: Season) {
        self.season = season
        super.init(frame: .zero)
        isOpaque = false
        isUserInteractionEnabled = false
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        link?.invalidate()
        link = nil
        guard window != nil else { return }
        let l = CADisplayLink(target: self, selector: #selector(step))
        l.preferredFramesPerSecond = 30
        l.add(to: .main, forMode: .common)
        link = l
    }

    @objc private func step(_ l: CADisplayLink) {
        if begun == 0 { begun = l.timestamp }
        t = (l.timestamp - begun) / 4
        if t >= 1 { removeFromSuperview() } else { setNeedsDisplay() }
    }

    override func draw(_ rect: CGRect) {
        guard let g = UIGraphicsGetCurrentContext() else { return }
        for i in 0..<Self.count {
            let start = Double(i * i * 7 % 23) / 22 * 0.45 // looks random, and is the same each time
            let p = (t - start) / 0.55
            guard (0...1).contains(p) else { continue }
            let sway = CGFloat(sin(p * 6 + Double(i))) * 10
            let x: CGFloat = bounds.width * (CGFloat(i) + 0.5) / CGFloat(Self.count) + sway
            let y: CGFloat = -16 + (bounds.height + 32) * CGFloat(p)
            let r = CGFloat(3 + i % 3)
            switch season {
            case .christmas:
                let dot = UIBezierPath(arcCenter: CGPoint(x: x, y: y), radius: r, startAngle: 0, endAngle: .pi * 2, clockwise: true)
                UIColor(argb: i % 4 == 0 ? 0xE6FFC145 : 0xD9FFFFFF).setFill()
                dot.fill()
                UIColor(argb: 0x33506070).setStroke() // so white is visible on light themes
                dot.stroke()
            case .avurudu:
                g.saveGState()
                g.translateBy(x: x, y: y)
                g.rotate(by: CGFloat(p) * .pi * 2 + CGFloat(i * 40) * .pi / 180)
                UIColor(argb: i % 3 == 0 ? 0xE6FFB300 : 0xE6D8372B).setFill()
                UIBezierPath(ovalIn: CGRect(x: -r * 1.8, y: -r * 0.8, width: r * 3.6, height: r * 1.6)).fill()
                g.restoreGState()
            case .vesak:
                UIColor(argb: Self.lanterns[i % Self.lanterns.count]).setFill()
                let path = UIBezierPath()
                path.move(to: CGPoint(x: x, y: y - r * 2))
                path.addLine(to: CGPoint(x: x + r * 1.6, y: y))
                path.addLine(to: CGPoint(x: x, y: y + r * 2))
                path.addLine(to: CGPoint(x: x - r * 1.6, y: y))
                path.close()
                path.fill()
                g.fill(CGRect(x: x - r * 0.3, y: y + r * 2, width: r * 0.6, height: r * 1.4))
            }
        }
    }
}
