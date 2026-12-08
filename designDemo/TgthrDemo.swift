import SwiftUI

@main
struct TgthrDemoApp: App {
    var body: some Scene {
        WindowGroup { DemoRoot() }
    }
}

private enum Accent: String, CaseIterable {
    case neutral = "нейтральный"
    case rose = "розовый"
    case blue = "синий"
}

private enum Appearance: String, CaseIterable {
    case system = "системная"
    case light = "светлая"
    case dark = "тёмная"

    var scheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

private enum LocationState: String, CaseIterable {
    case recent = "актуальная точка"
    case stale = "последняя известная точка"
    case disconnected = "половинка не подключена"
    case waiting = "геопозиция пока недоступна"
    case failed = "не удалось обновить геопозицию"

    var hasPoint: Bool { self == .recent || self == .stale }
}

private enum Tab: String, CaseIterable {
    case map = "карта"
    case chat = "чат"
    case profile = "профиль"

    var icon: String {
        switch self {
        case .map: "map"
        case .chat: "bubble.left"
        case .profile: "person.crop.circle"
        }
    }
}

private struct Palette {
    let background, surface, inset, text, muted, action, onAction, outline, selection, onSelection: Color

    init(_ accent: Accent, dark: Bool) {
        let values: [UInt32]
        switch (accent, dark) {
        case (.neutral, false):
            values = [0xF5F5F5, 0xFCFCFC, 0xE9E9E9, 0x181818, 0x4F4F4F, 0x333333, 0xF8F8F8, 0x777777, 0xE9E9E9, 0x4F4F4F]
        case (.neutral, true):
            values = [0x141414, 0x202020, 0x2A2A2A, 0xF2F2F2, 0xBCBCBC, 0xE4E4E4, 0x222222, 0x808080, 0x252525, 0xBCBCBC]
        case (.rose, false):
            values = [0xF9EFF2, 0xFFF9FB, 0xF1E0E6, 0x181818, 0x624953, 0xC21654, 0xFFF5F8, 0x8A6572, 0xF6D6E1, 0x5B1630]
        case (.rose, true):
            values = [0x21161C, 0x2C1C24, 0x39252E, 0xF2F2F2, 0xD8B8C5, 0xFF94BC, 0x400B24, 0xAC8293, 0x58273B, 0xFFD8E5]
        case (.blue, false):
            values = [0xEDF4FA, 0xF7FBFF, 0xDFEAF4, 0x181818, 0x41566B, 0x1264CC, 0xF3F9FF, 0x657D95, 0xCFE6FA, 0x113862]
        case (.blue, true):
            values = [0x151D27, 0x1B2735, 0x223245, 0xF2F2F2, 0xB4C9DF, 0x82C6FF, 0x0C2A49, 0x829CB8, 0x263F59, 0xD4EAFF]
        }
        let colors = values.map { hex in
            Color(red: Double(hex >> 16) / 255, green: Double((hex >> 8) & 255) / 255, blue: Double(hex & 255) / 255)
        }
        (background, surface, inset, text, muted, action, onAction, outline, selection, onSelection) =
            (colors[0], colors[1], colors[2], colors[3], colors[4], colors[5], colors[6], colors[7], colors[8], colors[9])
    }
}

private func manrope(_ weight: String, _ size: CGFloat, relativeTo style: Font.TextStyle) -> Font {
    .custom("Manrope-\(weight)", size: size, relativeTo: style)
}

private struct DemoRoot: View {
    @AppStorage("accent") private var accent: Accent = .rose
    @AppStorage("appearance") private var appearance: Appearance = .system

    var body: some View {
        DemoScreen(accent: $accent, appearance: $appearance)
            .preferredColorScheme(appearance.scheme)
    }
}

private struct DemoScreen: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Binding var accent: Accent
    @Binding var appearance: Appearance
    @State private var tab = Tab.map
    @State private var point = LocationState.recent
    @State private var expanded = false
    @State private var broadcasting = false
    @State private var dialog: DemoDialog?
    @State private var center = DemoMap.initialCenter

    private enum DemoDialog: String, Identifiable {
        case pairing, login
        var id: String { rawValue }
    }

    private var palette: Palette { Palette(accent, dark: scheme == .dark) }

    var body: some View {
        VStack(spacing: 0) {
            switch tab {
            case .map: mapScreen
            case .chat: page("чат") {
                card {
                    Label("экран в разработке", systemImage: "bubble.left")
                        .font(manrope("SemiBold", 17, relativeTo: .headline))
                }
            }
            case .profile: profileScreen
            }
            navigation
        }
        .background(palette.background.ignoresSafeArea())
        .foregroundStyle(palette.text)
        .tint(palette.action)
        .font(manrope("Regular", 15, relativeTo: .body))
        .sheet(item: $dialog) { activeDialog in
            DemoForm(isLogin: activeDialog == .login, palette: palette) {
                if activeDialog == .pairing { point = .recent }
                dialog = nil
            }
        }
    }

    private var mapScreen: some View {
        ViewThatFits(in: .vertical) {
            VStack(spacing: 0) {
                map.frame(minHeight: 230, maxHeight: .infinity)
                locationPanel
            }
            ScrollView {
                VStack(spacing: 0) {
                    map.frame(height: 300)
                    locationPanel
                }
            }
        }
    }

    private var map: some View {
        DemoMap(center: $center, showsPartner: point.hasPoint)
        .overlay(alignment: .top) {
            HStack(alignment: .top) {
                HStack(spacing: 7) {
                    if let logo = UIImage(named: "togetha_logo.png") {
                        Image(uiImage: logo).resizable().scaledToFit().frame(width: 24, height: 24)
                            .accessibilityHidden(true)
                    }
                    Text("tgthr").font(manrope("ExtraBold", 22, relativeTo: .title2))
                }
                .padding(.horizontal, 12).padding(.vertical, 7)
                .background(palette.surface, in: .capsule)
                Spacer()
                iconButton("моя геопозиция", icon: "location") { focus(DemoMap.own) }
            }
            .padding(16)
        }
        .clipShape(.rect(bottomLeadingRadius: 24, bottomTrailingRadius: 24))
    }

    private var locationPanel: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: point.hasPoint ? "heart.fill" : "location.slash")
                    .foregroundStyle(palette.onSelection)
                    .frame(width: 48, height: 48)
                    .background(palette.selection, in: .rect(cornerRadius: 16))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                    Text(point == .recent ? "геопозиция половинки" : point.rawValue)
                        .font(manrope("Bold", 22, relativeTo: .title2))
                        .accessibilityAddTraits(.isHeader)
                    if point.hasPoint {
                        Text(point == .recent ? "обновлено 3 мин назад" : "обновлено 2 ч назад")
                            .foregroundStyle(palette.muted)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if point.hasPoint {
                    iconButton(expanded ? "свернуть детали" : "раскрыть детали",
                               icon: expanded ? "chevron.down" : "chevron.up") {
                        animate { expanded.toggle() }
                    }
                }
            }

            if point.hasPoint {
                if expanded {
                    card {
                        Label("точность ±25 м", systemImage: "scope")
                        Label("санкт-петербург", systemImage: "mappin")
                    }
                }
                primary("показать на карте", icon: "location") { focus(DemoMap.partner) }
            } else if point == .disconnected {
                primary("подключить половинку", icon: "link") { dialog = .pairing }
            } else if point == .failed {
                primary("повторить", icon: "arrow.clockwise") { point = .recent }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(palette.surface, in: .rect(cornerRadius: 24))
        .padding(.horizontal, 12)
        .padding(.top, 8)
    }

    private var profileScreen: some View {
        page("профиль") {
            card {
                Text("половинка").font(manrope("Bold", 18, relativeTo: .headline))
                Text(point == .disconnected ? point.rawValue : "демо-пара подключена")
                    .foregroundStyle(palette.muted)
                Button(point == .disconnected ? "подключить половинку" : "открыть приглашение") {
                    dialog = .pairing
                }
                .frame(minHeight: 44, alignment: .leading)
            }
            card {
                Toggle("фоновая трансляция", isOn: $broadcasting)
                    .font(manrope("Bold", 18, relativeTo: .headline))
                Text(broadcasting ? "трансляция включена в демо" : "трансляция выключена")
                    .foregroundStyle(palette.muted)
            }
            card {
                Text("настройки демо").font(manrope("Bold", 18, relativeTo: .headline))
                    .accessibilityAddTraits(.isHeader)
                Picker("тема", selection: $appearance) {
                    ForEach(Appearance.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                }
                Picker("акцент", selection: $accent) {
                    ForEach(Accent.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                }
                Picker("состояние карты", selection: $point) {
                    ForEach(LocationState.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                }
                Button("посмотреть экран входа") { dialog = .login }
                    .frame(minHeight: 44, alignment: .leading)
            }
            .tint(palette.text)
        }
    }

    private var navigation: some View {
        HStack(spacing: 4) {
            ForEach(Tab.allCases, id: \.self) { item in
                let selected = item == tab
                Button {
                    animate { tab = item }
                } label: {
                    VStack(spacing: 4) {
                        Image(systemName: item.icon).font(.system(size: 18, weight: .semibold))
                        Text(item.rawValue).font(manrope("SemiBold", 13, relativeTo: .caption))
                    }
                    .foregroundStyle(selected ? palette.onSelection : palette.muted)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .padding(.vertical, 2)
                    .background(selected ? palette.selection : .clear, in: .capsule)
                    .overlay(Capsule().strokeBorder(selected ? palette.outline : .clear))
                    .shadow(color: selected ? palette.action.opacity(scheme == .dark ? 0.26 : 0.12) : .clear, radius: 7)
                    .contentShape(.capsule)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .padding(4)
        .background(palette.surface, in: .capsule)
        .padding(.horizontal, 16)
        .padding(.top, 8)
    }

    private func page<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(title)
                    .font(manrope("ExtraBold", 34, relativeTo: .largeTitle))
                    .accessibilityAddTraits(.isHeader)
                content()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
        }
    }

    private func card<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 8, content: content)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(palette.inset, in: .rect(cornerRadius: 18))
    }

    private func iconButton(_ title: String, icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 17, weight: .semibold))
                .frame(width: 44, height: 44)
                .background(palette.surface, in: .circle)
                .overlay(Circle().strokeBorder(palette.outline))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
    }

    private func primary(_ title: String, icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { Label(title, systemImage: icon) }
            .buttonStyle(PrimaryStyle(palette: palette))
    }

    private func focus(_ point: CGPoint) {
        animate { center = point }
    }

    private func animate(_ update: () -> Void) {
        withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.2), update)
    }
}

private struct PrimaryStyle: ButtonStyle {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.isEnabled) private var enabled
    let palette: Palette

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(manrope("SemiBold", 17, relativeTo: .headline))
            .multilineTextAlignment(.center)
            .foregroundStyle(enabled ? palette.onAction : palette.muted)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(enabled ? palette.action : palette.inset, in: .capsule)
            .overlay {
                Capsule().strokeBorder(
                    LinearGradient(colors: [palette.onAction.opacity(enabled ? 0.45 : 0), .clear],
                                   startPoint: configuration.isPressed ? .topTrailing : .topLeading, endPoint: .bottom),
                    lineWidth: 1
                )
            }
            .shadow(color: enabled ? palette.action.opacity(scheme == .dark ? 0.32 : 0.17) : .clear,
                    radius: configuration.isPressed ? 4 : 9, y: 2)
    }
}

private struct DemoForm: View {
    @Environment(\.dismiss) private var dismiss
    let isLogin: Bool
    let palette: Palette
    let onComplete: () -> Void
    @State private var enteringCode = false
    @State private var value = ""
    @State private var invalid = false

    private var isPhone: Bool { isLogin && !enteringCode }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Button("закрыть", systemImage: "xmark") { dismiss() }
                    .frame(minHeight: 44)
                Text(isPhone ? "вход" : isLogin ? "код подтверждения" : "подключить половинку")
                    .font(manrope("ExtraBold", 34, relativeTo: .largeTitle))
                    .accessibilityAddTraits(.isHeader)

                if !isLogin && !enteringCode {
                    Label("демо-приглашение", systemImage: "link")
                    Text("246810")
                        .font(.custom("GoogleSansMono-Medium", size: 26, relativeTo: .title))
                        .padding(16).background(palette.inset, in: .rect(cornerRadius: 14))
                    Button("ввести код вручную") { enteringCode = true }
                        .buttonStyle(PrimaryStyle(palette: palette))
                } else {
                    Text(isPhone ? "номер телефона" : "код").foregroundStyle(palette.muted)
                    TextField(isPhone ? "+7 900 000 00 00" : "246810", text: $value)
                        .font(.custom("GoogleSansMono-Medium", size: 20, relativeTo: .body))
                        .keyboardType(isPhone ? .phonePad : .numberPad)
                        .textContentType(isPhone ? .telephoneNumber : .oneTimeCode)
                        .padding(14)
                        .background(palette.inset, in: .rect(cornerRadius: 14))
                        .accessibilityLabel(isPhone ? "номер телефона" : "код")
                        .onChange(of: value) { _, _ in invalid = false }
                    if invalid {
                        Label(isPhone ? "введите номер целиком" : "код не совпал", systemImage: "exclamationmark.circle")
                            .foregroundStyle(palette.text)
                    }
                    Text(isPhone ? "используйте любой тестовый номер" : "тестовый код 246810")
                        .foregroundStyle(palette.muted)
                    Button(isPhone ? "получить код" : "подтвердить", action: submit)
                        .buttonStyle(PrimaryStyle(palette: palette))
                }
            }
            .padding(20)
        }
        .background(palette.background.ignoresSafeArea())
        .foregroundStyle(palette.text)
        .font(manrope("Regular", 15, relativeTo: .body))
        .tint(palette.text)
    }

    private func submit() {
        let digits = value.filter(\.isNumber)
        if isPhone && (10...15).contains(digits.count) {
            enteringCode = true
            value = ""
        } else if !isPhone && digits == "246810" {
            onComplete()
        } else {
            invalid = true
        }
    }
}

private struct DemoMap: View {
    @Environment(\.colorScheme) private var scheme
    @GestureState private var drag = CGSize.zero
    @Binding var center: CGPoint
    let showsPartner: Bool

    static let initialCenter = CGPoint(x: 0.5, y: 0.5)
    static let own = CGPoint(x: 0.32, y: 0.65)
    static let partner = CGPoint(x: 0.62, y: 0.44)

    private var dark: Bool { scheme == .dark }
    private var land: Color { dark ? Color(red: 0.14, green: 0.17, blue: 0.20) : Color(red: 0.91, green: 0.90, blue: 0.86) }
    private var minorRoad: Color { dark ? Color(red: 0.21, green: 0.25, blue: 0.29) : Color(red: 0.98, green: 0.97, blue: 0.94) }
    private var water: Color { dark ? Color(red: 0.09, green: 0.21, blue: 0.29) : Color(red: 0.70, green: 0.83, blue: 0.87) }
    private var park: Color { dark ? Color(red: 0.16, green: 0.24, blue: 0.22) : Color(red: 0.80, green: 0.87, blue: 0.75) }
    private var label: Color { dark ? Color(red: 0.81, green: 0.86, blue: 0.89) : Color(red: 0.21, green: 0.28, blue: 0.31) }

    var body: some View {
        GeometryReader { proxy in
            let scale = max(proxy.size.width, proxy.size.height)
            let origin = CGPoint(x: proxy.size.width / 2 - center.x * scale + drag.width,
                                 y: proxy.size.height / 2 - center.y * scale + drag.height)
            let partner = project(Self.partner, origin, scale)
            let own = project(Self.own, origin, scale)
            ZStack(alignment: .topLeading) {
                land
                Canvas { context, _ in
                    drawMap(context, origin: origin, scale: scale)
                }
                Circle()
                    .fill(Color(red: 0.08, green: 0.36, blue: 0.75))
                    .overlay(Circle().strokeBorder(.white, lineWidth: 3))
                    .frame(width: 20, height: 20)
                    .position(own)
                    .accessibilityLabel("моя геопозиция")
                if showsPartner {
                    Circle()
                        .fill(Color(red: 0.66, green: 0.09, blue: 0.29).opacity(0.16))
                        .frame(width: 80, height: 80)
                        .position(partner)
                        .accessibilityHidden(true)
                    Image(systemName: "heart.fill")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Color(red: 1, green: 0.96, blue: 0.98))
                        .frame(width: 44, height: 44)
                        .background(Color(red: 0.66, green: 0.09, blue: 0.29), in: .circle)
                        .overlay(Circle().strokeBorder(.white.opacity(0.92), lineWidth: 3))
                        .shadow(color: .black.opacity(0.24), radius: 8, y: 3)
                        .position(partner)
                        .accessibilityLabel("точка половинки")
                }
            }
            .clipped()
            .contentShape(.rect)
            .gesture(
                DragGesture()
                    .updating($drag) { value, state, _ in state = value.translation }
                    .onEnded { value in
                        center = CGPoint(x: min(0.83, max(0.17, center.x - value.translation.width / scale)),
                                         y: min(0.83, max(0.17, center.y - value.translation.height / scale)))
                    }
            )
            .overlay(alignment: .bottomLeading) {
                Text("схема · демо")
                    .font(manrope("SemiBold", 12, relativeTo: .caption))
                    .foregroundStyle(label)
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .background(land, in: .capsule)
                    .padding(14)
            }
        }
    }

    private func project(_ point: CGPoint, _ origin: CGPoint, _ scale: CGFloat) -> CGPoint {
        CGPoint(x: origin.x + point.x * scale, y: origin.y + point.y * scale)
    }

    private func drawMap(_ context: GraphicsContext, origin: CGPoint, scale: CGFloat) {
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint { project(CGPoint(x: x, y: y), origin, scale) }
        func line(_ start: CGPoint, _ end: CGPoint, color: Color, width: CGFloat) {
            var path = Path()
            path.move(to: start)
            path.addLine(to: end)
            context.stroke(path, with: .color(color), lineWidth: width)
        }
        func green(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat) {
            let frame = CGRect(origin: point(x, y), size: CGSize(width: width * scale, height: height * scale))
            context.fill(Path(roundedRect: frame, cornerRadius: 12), with: .color(park))
        }

        green(0.49, 0.21, 0.23, 0.17)
        green(0.12, 0.69, 0.25, 0.17)
        green(0.70, 0.59, 0.26, 0.16)

        for index in -14 ... 24 {
            let offset = CGFloat(index) * 0.075
            line(point(offset - 0.50, -1), point(offset + 0.62, 2),
                 color: minorRoad, width: index.isMultiple(of: 4) ? 7 : 3)
            line(point(-1, offset + 0.38), point(2, offset - 0.64),
                 color: minorRoad, width: index.isMultiple(of: 5) ? 7 : 3)
        }

        var river = Path()
        river.move(to: point(-0.9, 0.23))
        river.addCurve(to: point(0.39, 0.41), control1: point(-0.12, 0.09), control2: point(0.18, 0.17))
        river.addCurve(to: point(0.98, 0.83), control1: point(0.52, 0.64), control2: point(0.71, 0.67))
        river.addCurve(to: point(2.0, 0.72), control1: point(1.34, 1.01), control2: point(1.54, 0.90))
        context.stroke(river, with: .color(water), style: StrokeStyle(lineWidth: scale * 0.096, lineCap: .round))

        line(point(0.31, 0.56), point(0.54, 0.40), color: minorRoad, width: 7)
        line(point(0.57, 0.71), point(0.76, 0.58), color: minorRoad, width: 6)

        context.draw(Text("летний сад").font(manrope("SemiBold", 11, relativeTo: .caption)).foregroundStyle(label),
                     at: point(0.58, 0.29))
        context.draw(Text("нева").font(manrope("Bold", 12, relativeTo: .caption)).foregroundStyle(label),
                     at: point(0.49, 0.53))
        context.draw(Text("дворцовая площадь").font(manrope("Medium", 10, relativeTo: .caption)).foregroundStyle(label),
                     at: point(0.34, 0.77))
    }
}
