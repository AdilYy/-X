package com.x.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AddCircle
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.Audio
import top.yukonga.miuix.kmp.icon.symbol.AuthenticityCheck
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.BackupData
import top.yukonga.miuix.kmp.icon.symbol.Calculator
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.DigitalStatistics
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Forward
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.IdCard
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Location
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Log1
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.MyDevice
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.PadDevice
import top.yukonga.miuix.kmp.icon.symbol.Phone
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Scan
import top.yukonga.miuix.kmp.icon.symbol.Security2
import top.yukonga.miuix.kmp.icon.symbol.Send
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.SharedMembers
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.Smile
import top.yukonga.miuix.kmp.icon.symbol.Steps
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Stopwatch
import top.yukonga.miuix.kmp.icon.symbol.SuperXiaoai
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.icon.symbol.Tasks
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.icon.symbol.Video
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.toImageVector

/** 功能与设置项的语义图标。 */
internal object XIcons {
    val Search by lazy { MiuixIcons.Symbol.Search.toImageVector() }
    val AddCircle by lazy { MiuixIcons.Symbol.AddCircle.toImageVector() }
    val Ai by lazy { MiuixIcons.Symbol.Ai.toImageVector() }
    val Assistant by lazy { MiuixIcons.Symbol.SuperXiaoai.toImageVector() }
    val Xposed by lazy { xposedIcon() }
    val ArrowRight by lazy { MiuixIcons.Symbol.Next.toImageVector(weight = SymbolWeights.Light) }
    val Audio by lazy { MiuixIcons.Symbol.Audio.toImageVector() }
    val AuthenticityCheck by lazy { MiuixIcons.Symbol.AuthenticityCheck.toImageVector() }
    val Back by lazy { MiuixIcons.Symbol.Back.toImageVector(weight = SymbolWeights.Light) }
    val Backup by lazy { MiuixIcons.Symbol.BackupData.toImageVector() }
    val Cache by lazy { MiuixIcons.Symbol.Backup.toImageVector() }
    val Calculator by lazy { MiuixIcons.Symbol.Calculator.toImageVector() }
    val Copy by lazy { MiuixIcons.Symbol.Copy.toImageVector() }
    val Delete by lazy { MiuixIcons.Symbol.Delete.toImageVector() }
    val Diagnostics by lazy { MiuixIcons.Symbol.Log1.toImageVector() }
    val Document by lazy { MiuixIcons.Symbol.Document.toImageVector() }
    val Download by lazy { MiuixIcons.Symbol.Download.toImageVector() }
    val Edit by lazy { MiuixIcons.Symbol.Edit.toImageVector() }
    val Emoji by lazy { MiuixIcons.Symbol.Smile.toImageVector() }
    val Forward by lazy { MiuixIcons.Symbol.Forward.toImageVector() }
    val GridView by lazy { MiuixIcons.Symbol.GridView.toImageVector() }
    val Hide by lazy { MiuixIcons.Symbol.Hide.toImageVector() }
    val Home by lazy { MiuixIcons.Symbol.HomeScreen.toImageVector() }
    val IdCard by lazy { MiuixIcons.Symbol.IdCard.toImageVector() }
    val Image by lazy { MiuixIcons.Symbol.Image.toImageVector() }
    val Import by lazy { MiuixIcons.Symbol.Import.toImageVector() }
    val Info by lazy { MiuixIcons.Symbol.Info.toImageVector() }
    val Link by lazy { MiuixIcons.Symbol.Link.toImageVector() }
    val ListView by lazy { MiuixIcons.Symbol.ListView.toImageVector() }
    val Location by lazy { MiuixIcons.Symbol.Location.toImageVector() }
    val Lock by lazy { MiuixIcons.Symbol.Lock.toImageVector() }
    val Members by lazy { MiuixIcons.Symbol.SharedMembers.toImageVector() }
    val Messages by lazy { MiuixIcons.Symbol.Messages.toImageVector() }
    val Notes by lazy { MiuixIcons.Symbol.Notes.toImageVector() }
    val Ok by lazy { MiuixIcons.Symbol.Ok.toImageVector() }
    val Phone by lazy { MiuixIcons.Symbol.Phone.toImageVector() }
    val Refresh by lazy { MiuixIcons.Symbol.Refresh.toImageVector() }
    val Scan by lazy { MiuixIcons.Symbol.Scan.toImageVector() }
    val Send by lazy { MiuixIcons.Symbol.Send.toImageVector() }
    val Settings by lazy { MiuixIcons.Symbol.Settings.toImageVector() }
    val Shield by lazy { MiuixIcons.Symbol.Security2.toImageVector() }
    val Show by lazy { MiuixIcons.Symbol.Show.toImageVector() }
    val Smartphone by lazy { MiuixIcons.Symbol.MyDevice.toImageVector() }
    val Statistics by lazy { MiuixIcons.Symbol.DigitalStatistics.toImageVector() }
    val Steps by lazy { MiuixIcons.Symbol.Steps.toImageVector() }
    val Stopwatch by lazy { MiuixIcons.Symbol.Stopwatch.toImageVector() }
    val Tablet by lazy { MiuixIcons.Symbol.PadDevice.toImageVector() }
    val Tag by lazy { MiuixIcons.Symbol.Tags.toImageVector() }
    val Tasks by lazy { MiuixIcons.Symbol.Tasks.toImageVector() }
    val Theme by lazy { MiuixIcons.Symbol.Theme.toImageVector() }
    val Tune by lazy { MiuixIcons.Symbol.Tune.toImageVector() }
    val Video by lazy { MiuixIcons.Symbol.Video.toImageVector() }
    val Undo by lazy { MiuixIcons.Symbol.Undo.toImageVector() }

    val Blur by lazy {
        outline("Blur", "M5 4 H19 A2 2 0 0 1 21 6 V18 A2 2 0 0 1 19 20 H5 A2 2 0 0 1 3 18 V6 A2 2 0 0 1 5 4 Z M7 8 V16 M11 7 V10 M11 14 V17 M15 8 V12 M15 16 H15.01 M18 10 H18.01 M18 14 H18.01")
    }
    val ExpandLess by lazy {
        outline("ExpandLess", "M6 15 L12 9 L18 15")
    }
    val ExpandMore by lazy {
        outline("ExpandMore", "M6 9 L12 15 L18 9")
    }
    val FloatingBar by lazy {
        outline("FloatingBar", "M5 3 H19 A2 2 0 0 1 21 5 V19 A2 2 0 0 1 19 21 H5 A2 2 0 0 1 3 19 V5 A2 2 0 0 1 5 3 Z M8 14 H16 A2 2 0 0 1 16 18 H8 A2 2 0 0 1 8 14 Z M8 7 H16 M8 10 H13")
    }
    val Restart by lazy {
        outline("Restart", "M4 9 A8.5 8.5 0 1 1 4 16 M4 9 V3 M4 9 H10")
    }
    val TypingOff by lazy {
        outline("TypingOff", "M8 5 H20 A1 1 0 0 1 21 6 V16 M16 19 H4 A1 1 0 0 1 3 18 V9 M7 9 H7.01 M11 9 H11.01 M15 9 H15.01 M18 9 H18.01 M7 13 H7.01 M11 13 H11.01 M15 13 H15.01 M8 16 H12 M3 3 L21 21")
    }
    val UpdateOff by lazy {
        outline("UpdateOff", "M8 4 A9 9 0 0 1 20 16 M16 20 A9 9 0 0 1 4 8 M12 15 V8 M9 11 L12 8 L15 11 M3 3 L21 21")
    }
    val RockPaperScissors by lazy {
        outline("RockPaperScissors", "M8 13 L6.5 6.5 C6 4 8.5 3.5 9 5.5 L10.5 10 L11 4.5 C11.3 2.5 14 2.6 13.9 5 L13.4 11 L15 9.5 C16.5 8.5 18 10 17 11.5 L15.5 13 H17 C20 13 21 16 19 18.5 L17 21 H10 L7 18 L4 14.5 C2.5 12.7 4 11 5.5 12 Z")
    }
    val Repeat by lazy {
        outline("Repeat", "M4 8 H17 A3 3 0 0 1 20 11 M7 5 L4 8 L7 11 M20 16 H7 A3 3 0 0 1 4 13 M17 13 L20 16 L17 19")
    }
    val Heart by lazy {
        outline("Heart", "M12 20.2 C12 20.2 3.2 14.3 3.2 8.6 C3.2 5.7 5.5 3.6 8.1 3.6 C10.1 3.6 11.2 4.8 12 5.9 C12.8 4.8 13.9 3.6 15.9 3.6 C18.5 3.6 20.8 5.7 20.8 8.6 C20.8 14.3 12 20.2 12 20.2 Z")
    }
    val Dice by lazy {
        outline("Dice", "M6 3 H18 A3 3 0 0 1 21 6 V18 A3 3 0 0 1 18 21 H6 A3 3 0 0 1 3 18 V6 A3 3 0 0 1 6 3 Z M7.5 7.5 H7.51 M16.5 7.5 H16.51 M12 12 H12.01 M7.5 16.5 H7.51 M16.5 16.5 H16.51")
    }
    val Wallet by lazy {
        outline("Wallet", "M4 7 V5.5 A2 2 0 0 1 6 3.5 H17 V7 M4 7 H19 A2 2 0 0 1 21 9 V18 A2 2 0 0 1 19 20 H5 A2 2 0 0 1 3 18 V9 A2 2 0 0 1 5 7 M21 11 H16 A2 2 0 0 0 16 16 H21 M16.5 13.5 H16.51")
    }
    val RedPacket by lazy {
        outline("RedPacket", "M7 3 H17 A2 2 0 0 1 19 5 V19 A2 2 0 0 1 17 21 H7 A2 2 0 0 1 5 19 V5 A2 2 0 0 1 7 3 Z M5 7 L12 11 L19 7 M14.5 14 A2.5 2.5 0 1 1 9.5 14 A2.5 2.5 0 1 1 14.5 14 Z M12 13 V15")
    }
    val AdsOff by lazy {
        outline("AdsOff", "M13 20 H5 A2 2 0 0 1 3 18 V6 A2 2 0 0 1 5 4 H19 A2 2 0 0 1 21 6 V10 M3 8 H21 M21.5 16.5 A5 5 0 1 1 11.5 16.5 A5 5 0 1 1 21.5 16.5 Z M13 20 L20 13")
    }
    val DeviceCheck by lazy {
        outline("DeviceCheck", "M6 4 H18 A2 2 0 0 1 20 6 V16 H4 V6 A2 2 0 0 1 6 4 Z M2 20 H22 M8.5 10 L11 12.5 L15.5 8")
    }
    val TextSize by lazy {
        outline("TextSize", "M3 5 H15 M9 5 V19 M16 12 H22 M19 12 V19")
    }
    val Sun by lazy {
        outline("Sun", "M16 12 A4 4 0 1 1 8 12 A4 4 0 1 1 16 12 Z M12 2 V4 M12 20 V22 M2 12 H4 M20 12 H22 M5 5 L6.5 6.5 M17.5 17.5 L19 19 M5 19 L6.5 17.5 M17.5 6.5 L19 5")
    }
    val Moon by lazy {
        outline("Moon", "M21 12.8 A9 9 0 1 1 11.2 3 A7 7 0 0 0 21 12.8 Z")
    }
    val HorizontalSpacing by lazy {
        outline("HorizontalSpacing", "M3 5 V19 M21 5 V19 M7 12 H17 M10 9 L7 12 L10 15 M14 9 L17 12 L14 15")
    }
    val VerticalSpacing by lazy {
        outline("VerticalSpacing", "M5 3 H19 M5 21 H19 M12 7 V17 M9 10 L12 7 L15 10 M9 14 L12 17 L15 14")
    }
    val Warning by lazy {
        outline("Warning", "M10.3 4 A2 2 0 0 1 13.7 4 L21 17 A2 2 0 0 1 19.3 20 H4.7 A2 2 0 0 1 3 17 Z M12 8 V12.5 M12 16 H12.01")
    }
    val Database by lazy {
        outline("Database", "M20 6 A8 3 0 1 1 4 6 A8 3 0 1 1 20 6 Z M4 6 V18 A8 3 0 0 0 20 18 V6 M4 12 A8 3 0 0 0 20 12")
    }
    val Clock by lazy {
        outline("Clock", "M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 Z M12 7 V12 L15.5 14")
    }

    private fun outline(name: String, data: String): ImageVector = ImageVector.Builder(
            name = "X.$name", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
    ).addPath(
            pathData = PathParser().parsePathString(data).toNodes(),
            fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
    ).build()
}
