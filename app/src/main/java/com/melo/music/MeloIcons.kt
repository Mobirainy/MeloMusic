package com.melo.music

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Melo Music's icon facade.
 *
 * Every glyph is one of the Apache-2.0 Material Icons sources bundled with the
 * app under `androidx.compose.material.icons`. No phone-vendor assets are used.
 */
object MeloIcons {
    object Filled {
        val Back: ImageVector get() = Icons.Rounded.ArrowBack
        val Next: ImageVector get() = Icons.Rounded.ChevronRight
        val Close: ImageVector get() = Icons.Rounded.Close
        val Add: ImageVector get() = Icons.Rounded.Add
        val Volume: ImageVector get() = Icons.Rounded.Speaker
        val Photo: ImageVector get() = Icons.Rounded.LibraryMusic
        val GridSliders: ImageVector get() = Icons.Rounded.Tune
        val Favorite: ImageVector get() = Icons.Rounded.Favorite
        val Setting: ImageVector get() = Icons.Rounded.Settings
        val Headset: ImageVector get() = Icons.Rounded.AudioFile
        val UserCircle: ImageVector get() = Icons.Rounded.Person
        val Album: ImageVector get() = Icons.Rounded.Album
        val Share: ImageVector get() = Icons.Rounded.Share
        val Info: ImageVector get() = Icons.Outlined.Info
    }

    object Outlined {
        val Popup: ImageVector get() = Icons.Rounded.ChevronRight
        val Favorite: ImageVector get() = Icons.Outlined.FavoriteBorder
        val Delete: ImageVector get() = Icons.Outlined.Delete
        val More: ImageVector get() = Icons.Rounded.MoreHoriz
    }
}
