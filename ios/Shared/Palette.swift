import UIKit

extension UIColor {
    /// A colour written as AARRGGBB.
    convenience init(argb c: UInt32) {
        func part(_ shift: UInt32) -> CGFloat { CGFloat(c >> shift & 255) / 255 }
        self.init(red: part(16), green: part(8), blue: part(0), alpha: part(24))
    }
}

/// Colours of one theme. The background runs from `back` at the top to `back2` at the bottom.
struct Palette {
    let back, back2, key, special, pressed, ink, faint, accent, onAccent: UInt32
    /// Colours that drift slowly behind the keys.
    var moving: [UInt32]?

    private init(_ c: [UInt32], moving: [UInt32]? = nil) {
        (back, back2, key, special, pressed) = (c[0], c[1], c[2], c[3], c[4])
        (ink, faint, accent, onAccent) = (c[5], c[6], c[7], c[8])
        self.moving = moving
    }

    // Dark enough everywhere for white letters.
    private static func moving(_ accent: UInt32, _ onAccent: UInt32, _ c: [UInt32]) -> Palette {
        Palette([c[0], c[1], 0x33FF_FFFF, 0x1AFF_FFFF, 0x66FF_FFFF, 0xFFFF_FFFF, 0xFFE3_E9F0, accent, onAccent], moving: c)
    }

    var dark: Bool { ink == 0xFFFF_FFFF || ink == 0xFFF3_F5F7 }

    static func blend(_ from: UInt32, _ to: UInt32, _ t: Double) -> UInt32 {
        func part(_ shift: UInt32) -> UInt32 {
            UInt32(Double(from >> shift & 255) * (1 - t) + Double(to >> shift & 255) * t) << shift
        }
        return part(24) | part(16) | part(8) | part(0)
    }

    static let light = Palette([0xFFE9EDF1, 0xFFDDE3E9, 0xFFFFFFFF, 0xFFC5CDD6, 0xFFA9B5C2, 0xFF14181D, 0xFF56616D, 0xFF0B7A6B, 0xFFFFFFFF])
    static let darkOne = Palette([0xFF181B20, 0xFF121418, 0xFF333941, 0xFF23272D, 0xFF59626D, 0xFFF3F5F7, 0xFFAAB4C0, 0xFF4FD1B8, 0xFF04231D])
    static let lagoon = Palette([0xFF0C5C74, 0xFF083048, 0x33FFFFFF, 0x1AFFFFFF, 0x66FFFFFF, 0xFFFFFFFF, 0xFFC4E4EC, 0xFFFFC145, 0xFF33220A])
    static let sunset = Palette([0xFF7A2E52, 0xFF33204F, 0x33FFFFFF, 0x1AFFFFFF, 0x66FFFFFF, 0xFFFFFFFF, 0xFFF0CFDA, 0xFFFF9A62, 0xFF3A1405])
    static let paddy = Palette([0xFFDDEBCB, 0xFFC2DDB4, 0xFFFBFFF5, 0xFFA5C795, 0xFF8AB37A, 0xFF16240F, 0xFF46603A, 0xFF2D6A34, 0xFFFFFFFF])
    static let rose = Palette([0xFFFBE4E6, 0xFFF3CBD3, 0xFFFFFAFA, 0xFFE5A9B6, 0xFFD78FA0, 0xFF2E1219, 0xFF7A4552, 0xFFB3264E, 0xFFFFFFFF])
    static let night = Palette([0xFF000000, 0xFF000000, 0xFF1C1E22, 0xFF101114, 0xFF464B54, 0xFFF3F5F7, 0xFF9AA4B0, 0xFFFFC145, 0xFF2B1D00])
    static let forest = Palette([0xFF14402F, 0xFF0A2219, 0x2EFFFFFF, 0x17FFFFFF, 0x66FFFFFF, 0xFFFFFFFF, 0xFFB9DCCB, 0xFF9BE36D, 0xFF10260A])
    static let sky = Palette([0xFFDCEBFA, 0xFFC3DBF3, 0xFFFCFEFF, 0xFFA3C4E6, 0xFF86AFD9, 0xFF0D1E30, 0xFF3F5A76, 0xFF1B62B5, 0xFFFFFFFF])
    static let sand = Palette([0xFFF6EBD9, 0xFFEAD8BB, 0xFFFFFCF6, 0xFFD6BC92, 0xFFC4A678, 0xFF2A1F0F, 0xFF6C5637, 0xFFA8530F, 0xFFFFFFFF])
    static let aurora = moving(0xFF7CF5C4, 0xFF04281C, [0xFF0B2A4A, 0xFF0C6B63, 0xFF1F4E8C, 0xFF5B2A7A])
    static let ocean = moving(0xFFFFD166, 0xFF33260A, [0xFF04304F, 0xFF0A6C8C, 0xFF0B4A78, 0xFF127C7A])
    static let ember = moving(0xFFFFD08A, 0xFF3A1A05, [0xFF5A1732, 0xFFA8421F, 0xFF7A1F3D, 0xFF8A5A12])
}

enum Theme: String, CaseIterable {
    case phone, dark, night, lagoon, sunset, forest, light, paddy, rose, sky, sand, aurora, ocean, ember

    enum Group: String, CaseIterable { case auto, dark, light, moving }

    var group: Group {
        switch self {
        case .phone: return .auto
        case .dark, .night, .lagoon, .sunset, .forest: return .dark
        case .light, .paddy, .rose, .sky, .sand: return .light
        case .aurora, .ocean, .ember: return .moving
        }
    }

    /// nil follows the phone.
    var palette: Palette? {
        switch self {
        case .phone: return nil
        case .dark: return .darkOne
        case .night: return .night
        case .lagoon: return .lagoon
        case .sunset: return .sunset
        case .forest: return .forest
        case .light: return .light
        case .paddy: return .paddy
        case .rose: return .rose
        case .sky: return .sky
        case .sand: return .sand
        case .aurora: return .aurora
        case .ocean: return .ocean
        case .ember: return .ember
        }
    }
}
