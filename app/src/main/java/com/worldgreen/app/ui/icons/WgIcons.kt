package com.worldgreen.app.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Icônes du prototype (tracés SVG 24×24 Material, repris de src/template.html).
 * Évite la dépendance material-icons-extended (plus maintenue).
 */
object WgIcons {
    val Home: ImageVector by lazy { icon("home", "M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z") }
    val Search: ImageVector by lazy { icon("search", "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z") }
    val Camera: ImageVector by lazy { icon("camera", "M12 15.2a3.2 3.2 0 1 0 0-6.4 3.2 3.2 0 0 0 0 6.4zM9 2 7.17 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2h-3.17L15 2H9zm3 15c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5z") }
    val Map: ImageVector by lazy { icon("map", "M20.5 3l-.16.03L15 5.1 9 3 3.36 4.9c-.21.07-.36.25-.36.48V20.5c0 .28.22.5.5.5l.16-.03L9 18.9l6 2.1 5.64-1.9c.21-.07.36-.25.36-.48V3.5c0-.28-.22-.5-.5-.5zM15 19l-6-2.11V5l6 2.11V19z") }
    val Person: ImageVector by lazy { icon("person", "M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z") }
    val Back: ImageVector by lazy { icon("back", "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z") }
    val Bm: ImageVector by lazy { icon("bm", "M17 3H7c-1.1 0-2 .9-2 2v16l7-3 7 3V5c0-1.1-.9-2-2-2zm0 15-5-2.18L7 18V5h10v13z") }
    val BmOn: ImageVector by lazy { icon("bmOn", "M17 3H7c-1.1 0-2 .9-2 2v16l7-3 7 3V5c0-1.1-.9-2-2-2z") }
    val Moon: ImageVector by lazy { icon("moon", "M12 3a9 9 0 1 0 9 9c0-.46-.04-.92-.1-1.36a5.389 5.389 0 0 1-4.4 2.26 5.403 5.403 0 0 1-3.14-9.8c-.44-.06-.9-.1-1.36-.1z") }
    val Sun: ImageVector by lazy { icon("sun", "M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10zM11 1h2v3h-2zM11 20h2v3h-2zM1 11h3v2H1zM20 11h3v2h-3zM4.22 5.64l1.42-1.42 2.12 2.12-1.42 1.42zM16.24 17.66l1.42-1.42 2.12 2.12-1.42 1.42zM4.22 18.36l2.12-2.12 1.42 1.42-2.12 2.12zM16.24 6.34l2.12-2.12 1.42 1.42-2.12 2.12z") }
    val Close: ImageVector by lazy { icon("close", "M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z") }
    val Warn: ImageVector by lazy { icon("warn", "M1 21h22L12 2 1 21zm12-3h-2v-2h2v2zm0-4h-2v-4h2v4z") }
    val Flag: ImageVector by lazy { icon("flag", "M14.4 6 14 4H5v17h2v-7h5.6l.4 2h7V6z") }
    val Check: ImageVector by lazy { icon("check", "M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z") }
    val Cloud: ImageVector by lazy { icon("cloud", "M19.35 10.04A7.49 7.49 0 0 0 12 4C9.11 4 6.6 5.64 5.35 8.04A5.994 5.994 0 0 0 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96zM10 17l-3.5-3.5 1.41-1.41L10 14.17 15.18 9l1.41 1.41L10 17z") }
    val Open: ImageVector by lazy { icon("open", "M19 19H5V5h7V3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z") }
    val Add: ImageVector by lazy { icon("add", "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z") }
    val Shield: ImageVector by lazy { icon("shield", "M12 1 3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4z") }
    val Info: ImageVector by lazy { icon("info", "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-6h2v6zm0-8h-2V7h2v2z") }
    val Mushroom: ImageVector by lazy { icon("mushroom", "M12 3C6.48 3 2 6.58 2 11c0 .55.45 1 1 1h18c.55 0 1-.45 1-1 0-4.42-4.48-8-10-8zM9 13v6a3 3 0 0 0 6 0v-6z") }
    val Leaf: ImageVector by lazy { icon("leaf", "M6.05 8.05a7.007 7.007 0 0 0-.02 9.88c1.47-3.4 4.09-6.24 7.36-7.93A15.952 15.952 0 0 0 8.56 19.32a6.97 6.97 0 0 0 7.31-1.61C20.43 13.15 21 3 21 3S10.85 3.57 6.05 8.05z") }
    val Star: ImageVector by lazy { icon("star", "M12 17.27 18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z") }
    val Pin: ImageVector by lazy { icon("pin", "M12 2C8.13 2 5 5.13 5 9c0 5.25 7 13 7 13s7-7.75 7-13c0-3.87-3.13-7-7-7zm0 9.5a2.5 2.5 0 0 1 0-5 2.5 2.5 0 0 1 0 5z") }
    val Book: ImageVector by lazy { icon("book", "M18 2H6c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 4h5v8l-2.5-1.5L6 12V4z") }
    val Eat: ImageVector by lazy { icon("eat", "M11 9H9V2H7v7H5V2H3v7c0 2.12 1.66 3.84 3.75 3.97V22h2.5v-9.03C11.34 12.84 13 11.12 13 9V2h-2v7zm5-3v8h2.5v8H21V2c-2.76 0-5 2.24-5 4z") }
    val Med: ImageVector by lazy { icon("med", "M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-1 11h-4v4h-4v-4H6v-4h4V6h4v4h4v4z") }
    val Gavel: ImageVector by lazy { icon("gavel", "M1 21h12v2H1zM5.245 8.07l2.83-2.827 14.14 14.142-2.828 2.828zM12.317 1l5.657 5.656-2.83 2.83-5.654-5.66zM3.825 9.485l5.657 5.657-2.828 2.828-5.657-5.657z") }
    val Walk: ImageVector by lazy { icon("walk", "M13.5 5.5c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zM9.8 8.9 7 23h2.1l1.8-8 2.1 2v6h2v-7.5l-2.1-2 .6-3C14.8 12 16.8 13 19 13v-2c-1.9 0-3.5-1-4.3-2.4l-1-1.6c-.4-.6-1-1-1.7-1-.3 0-.5.1-.8.1L6 8.3V13h2V9.6l1.8-.7") }
    val Nav: ImageVector by lazy { icon("nav", "M12 2 4.5 20.29l.71.71L12 18l6.79 3 .71-.71z") }
    val Lock: ImageVector by lazy { icon("lock", "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z") }
    val Pause: ImageVector by lazy { icon("pause", "M6 19h4V5H6v14zm8-14v14h4V5h-4z") }
    val Play: ImageVector by lazy { icon("play", "M8 5v14l11-7z") }
    val History: ImageVector by lazy { icon("history", "M13 3a9 9 0 0 0-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42A8.954 8.954 0 0 0 13 21a9 9 0 0 0 0-18zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z") }
    val Cube: ImageVector by lazy { icon("cube", "M18.25 7.6l-5.5-3.18c-.46-.27-1.04-.27-1.5 0L5.75 7.6c-.46.27-.75.76-.75 1.3v6.35c0 .54.29 1.03.75 1.3l5.5 3.18c.46.27 1.04.27 1.5 0l5.5-3.18c.46-.27.75-.76.75-1.3V8.9c0-.54-.29-1.03-.75-1.3zM7 14.96v-4.62l4 2.32v4.61l-4-2.31zm5-4.03L8 8.61l4-2.31 4 2.31-4 2.32zm1 6.34v-4.61l4-2.32v4.62l-4 2.31zM7 2H3.5C2.67 2 2 2.67 2 3.5V7h2V4h3V2zm10 0h3.5c.83 0 1.5.67 1.5 1.5V7h-2V4h-3V2zM7 22H3.5c-.83 0-1.5-.67-1.5-1.5V17h2v3h3v2zm10 0h3.5c.83 0 1.5-.67 1.5-1.5V17h-2v3h-3v2z") }
    val Rot: ImageVector by lazy { icon("rot", "M12 6v3l4-4-4-4v3c-4.42 0-8 3.58-8 8 0 1.57.46 3.03 1.24 4.26L6.7 14.8A5.87 5.87 0 0 1 6 12c0-3.31 2.69-6 6-6zm6.76 1.74L17.3 9.2c.44.84.7 1.79.7 2.8 0 3.31-2.69 6-6 6v-3l-4 4 4 4v-3c4.42 0 8-3.58 8-8 0-1.57-.46-3.03-1.24-4.26z") }
    val Label: ImageVector by lazy { icon("label", "M17.63 5.84C17.27 5.33 16.67 5 16 5L5 5.01C3.9 5.01 3 5.9 3 7v10c0 1.1.9 1.99 2 1.99L16 19c.67 0 1.27-.33 1.63-.84L22 12l-4.37-6.16z") }
    val Center: ImageVector by lazy { icon("center", "M12 8c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4zm-7 7H3v4c0 1.1.9 2 2 2h4v-2H5v-4zM5 5h4V3H5c-1.1 0-2 .9-2 2v4h2V5zm14-2h-4v2h4v4h2V5c0-1.1-.9-2-2-2zm0 16h-4v2h4c1.1 0 2-.9 2-2v-4h-2v4z") }
    val Touch: ImageVector by lazy { icon("touch", "M9 11.24V7.5a2.5 2.5 0 0 1 5 0v3.74c1.21-.81 2-2.18 2-3.74C16 5.01 13.99 3 11.5 3S7 5.01 7 7.5c0 1.56.79 2.93 2 3.74zm9.84 4.63-4.54-2.26c-.17-.07-.35-.11-.54-.11H13v-6c0-.83-.67-1.5-1.5-1.5S10 6.67 10 7.5v10.74l-3.43-.72c-.08-.01-.15-.03-.24-.03-.31 0-.59.13-.79.33l-.79.8 4.94 4.94c.27.27.65.44 1.06.44h6.79c.75 0 1.33-.55 1.44-1.28l.75-5.27c.01-.07.02-.14.02-.2 0-.62-.38-1.16-.91-1.38z") }
    val Tree: ImageVector by lazy { icon("tree", "M17 12h2L12 2 5.05 12H7l-3.9 6h6.92v4h3.95v-4H21z") }
    val Layers: ImageVector by lazy { icon("layers", "M11.99 18.54l-7.37-5.73L3 14.07l9 7 9-7-1.63-1.27-7.38 5.74zM12 16l7.36-5.73L21 9l-9-7-9 7 1.63 1.27L12 16z") }
    val Fruit: ImageVector by lazy { icon("fruit", "M12 8.2c-1.6-1.1-3.4-1.4-5-.8C4.2 8.5 3 11.6 3.6 14.6 4.4 18.7 7.6 22 10 22c.8 0 1.3-.4 2-.4s1.2.4 2 .4c2.4 0 5.6-3.3 6.4-7.4.6-3-.6-6.1-3.4-7.2-1.6-.6-3.4-.3-5 .8zM12.8 6.6c.2-2.4 1.9-4.3 4.4-4.6-.1 2.5-1.9 4.4-4.4 4.6z") }
    val Root: ImageVector by lazy { icon("root", "M11 2h2v6.2l3.6-2.7 1.2 1.6-4.8 3.6v2.1l4.2 3.1-1.2 1.6-3-2.2V22h-2v-6.7l-3 2.2-1.2-1.6 4.2-3.1v-2.1L6.2 7.1l1.2-1.6L11 8.2z") }
    val Off3d: ImageVector by lazy { icon("off3d", "M21 19.74V8.9c0-.54-.29-1.03-.75-1.3l-5.5-3.18c-.46-.27-1.04-.27-1.5 0L9.6 5.82 21 19.74zM2.81 2.81 1.39 4.22 5.2 8.03c-.12.27-.2.56-.2.87v6.35c0 .54.29 1.03.75 1.3l5.5 3.18c.46.27 1.04.27 1.5 0l3.63-2.1 3.4 3.4 1.41-1.41L2.81 2.81z") }

    // Aliments, comparateur, classement, signalement d'atteinte (tracés du prototype)
    val Carrot: ImageVector by lazy { icon("carrot", "M15.4 8.6a2.6 2.6 0 0 0-3.7 0L3.3 20.1l.6.6 11.5-8.4a2.6 2.6 0 0 0 0-3.7zM15.6 7.2 19.8 3l1.2 1.2-4.2 4.2zM16.4 9.1l4.6-1.4.5 1.6-4.6 1.4zM14.2 6.9l.9-4.7 1.6.3-.9 4.7z") }
    val Tuber: ImageVector by lazy { icon("tuber", "M7 6.5C9.5 3.6 15.6 3.3 18.6 6.3c3 3 2.4 9-.6 11.6-3 2.6-8.6 3-11.5.3C3.6 15.5 4.5 9.4 7 6.5zm2 3.3a1 .7 0 1 0 2 0 1 .7 0 1 0-2 0zm4.6 2.4a1 .7 0 1 0 2 0 1 .7 0 1 0-2 0zm-3.4 3.4a1 .7 0 1 0 2 0 1 .7 0 1 0-2 0z", evenOdd = true) }
    val Wheat: ImageVector by lazy { icon("wheat", "M11.25 22V10h1.5v12zM12 2c1.2 1 1.2 3 0 4-1.2-1-1.2-3 0-4zM11.2 7.6c-.2 1.6-1.6 2.8-3.2 2.6.2-1.6 1.6-2.8 3.2-2.6zM12.8 7.6c1.6-.2 3 1 3.2 2.6-1.6.2-3-1-3.2-2.6zM11.2 11.1c-.2 1.6-1.6 2.8-3.2 2.6.2-1.6 1.6-2.8 3.2-2.6zM12.8 11.1c1.6-.2 3 1 3.2 2.6-1.6.2-3-1-3.2-2.6zM11.2 14.6c-.2 1.6-1.6 2.8-3.2 2.6.2-1.6 1.6-2.8 3.2-2.6zM12.8 14.6c1.6-.2 3 1 3.2 2.6-1.6.2-3-1-3.2-2.6z") }
    val Pod: ImageVector by lazy { icon("pod", "M3.5 19C5.5 12.5 12 6 20.5 4c0 6.5-6.5 13.5-15 15.5zM7.4 14.5a1.6 1.6 0 1 0 3.2 0 1.6 1.6 0 1 0-3.2 0zm3.2-3.1a1.6 1.6 0 1 0 3.2 0 1.6 1.6 0 1 0-3.2 0zm3.1-3.1a1.6 1.6 0 1 0 3.2 0 1.6 1.6 0 1 0-3.2 0z", evenOdd = true) }
    val Nut: ImageVector by lazy { icon("nut", "M12 2C8 6 6.5 10 6.5 14a5.5 5.5 0 0 0 11 0C17.5 10 16 6 12 2zm-.6 5.2c-.9 2.6-1.1 5.4-.4 8.6l-1 .2c-.8-3.4-.6-6.4.4-9.2z", evenOdd = true) }
    val Chili: ImageVector by lazy { icon("chili", "M14 7c4 0 6 3 5 7-1.2 4.6-7.6 8.4-15 7 5-2 7.5-5 8-8.5.3-3 .5-5.5 2-5.5zm0 0c0-2 1-3.5 3-4l.5 1.3C16 4.8 15.5 5.8 15.6 7z") }
    val Compare: ImageVector by lazy { icon("compare", "M9.01 14H2v2h7.01v3L13 15l-3.99-4v3zm5.98-1v-3H22V8h-7.01V5L11 9l3.99 4z") }
    val Rank: ImageVector by lazy { icon("rank", "M7.5 21H2V9h5.5v12zm7.25-18h-5.5v18h5.5V3zM22 11h-5.5v10H22V11z") }
    val Copy: ImageVector by lazy { icon("copy", "M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z") }
    val Swap: ImageVector by lazy { icon("swap", "M6.99 11 3 15l3.99 4v-3H14v-2H6.99v-3zM21 9l-3.99-4v3H10v2h7.01v3L21 9z") }
    val Gps: ImageVector by lazy { icon("gps", "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zm8.94 3A8.994 8.994 0 0 0 13 3.06V1h-2v2.06A8.994 8.994 0 0 0 3.06 11H1v2h2.06A8.994 8.994 0 0 0 11 20.94V23h2v-2.06A8.994 8.994 0 0 0 20.94 13H23v-2h-2.06zM12 19c-3.87 0-7-3.13-7-7s3.13-7 7-7 7 3.13 7 7-3.13 7-7 7z") }
    val Bank: ImageVector by lazy { icon("bank", "M4 10v7h3v-7H4zm6 0v7h3v-7h-3zM2 22h19v-3H2v3zm14-12v7h3v-7h-3zm-4.5-9L2 6v2h19V6l-9.5-5z") }
    val Calendar: ImageVector by lazy { icon("calendar", "M19 4h-1V2h-2v2H8V2H6v2H5c-1.11 0-2 .9-2 2v14a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm0 16H5V10h14v10zm0-12H5V6h14v2z") }

    private fun icon(name: String, path: String, evenOdd: Boolean = false): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = SolidColor(Color.Black),
            )
            .build()
}

/** Tracé brut de la feuille (logo et illustration de repli). */
const val LEAF_PATH = "M6.05 8.05a7.007 7.007 0 0 0-.02 9.88c1.47-3.4 4.09-6.24 7.36-7.93A15.952 15.952 0 0 0 8.56 19.32a6.97 6.97 0 0 0 7.31-1.61C20.43 13.15 21 3 21 3S10.85 3.57 6.05 8.05z"
