package io.github.girafic.viewerforpenpot.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R

/**
 * The app's icons: Penpot's own set (`Scripts/fetch-penpot-icons.py`), plus a few drawn in
 * its style where Penpot has none (`Scripts/penpot-icons-extra`). No Material icons
 * anywhere; every icon goes through here so one can be remapped in one place.
 */
enum class AppIcon(@DrawableRes val res: Int) {
    Add(R.drawable.ic_add), Delete(R.drawable.ic_delete), Folder(R.drawable.ic_folder),
    User(R.drawable.ic_user), Lock(R.drawable.ic_lock), Info(R.drawable.ic_info_i),
    Document(R.drawable.ic_document), Copy(R.drawable.ic_clipboard), Text(R.drawable.ic_text),
    Library(R.drawable.ic_library), Comments(R.drawable.ic_comments), Tick(R.drawable.ic_tick),
    Warning(R.drawable.ic_msg_warning), Expand(R.drawable.ic_expand),
    ExternalLink(R.drawable.ic_open_link), Help(R.drawable.ic_help), Image(R.drawable.ic_img),
    Pin(R.drawable.ic_pin), Board(R.drawable.ic_board), More(R.drawable.ic_menu),
    GridLayout(R.drawable.ic_view_as_icons), ListLayout(R.drawable.ic_view_as_list),
    History(R.drawable.ic_history), Recent(R.drawable.ic_clock), Edit(R.drawable.ic_curve),
    Notifications(R.drawable.ic_bell), Key(R.drawable.ic_key), Appearance(R.drawable.ic_contrast),
    Camera(R.drawable.ic_camera), Teams(R.drawable.ic_users), Send(R.drawable.ic_send),
    ChevronDown(R.drawable.ic_arrow_down), ChevronRight(R.drawable.ic_arrow_right),
    ChevronLeft(R.drawable.ic_arrow_left), Duplicate(R.drawable.ic_files),
    Restore(R.drawable.ic_reload), Unpin(R.drawable.ic_pin_off), AddComment(R.drawable.ic_comment_add),
    Close(R.drawable.ic_close), Template(R.drawable.ic_layout_template), Download(R.drawable.ic_download),
    Unpublish(R.drawable.ic_library_off), Leave(R.drawable.ic_exit), Play(R.drawable.ic_play),
    Share(R.drawable.ic_share), Filter(R.drawable.ic_filter), FilterActive(R.drawable.ic_filter_active),
    Mention(R.drawable.ic_at), Search(R.drawable.ic_search), Code(R.drawable.ic_code),
    Component(R.drawable.ic_component), BoardsThumbnail(R.drawable.ic_boards_thumbnail),
    Swatches(R.drawable.ic_swatches), Typography(R.drawable.ic_text_palette), Tokens(R.drawable.ic_tokens),
    // A password field's eye: show what was typed, hide it again.
    Shown(R.drawable.ic_shown), Hide(R.drawable.ic_hide),
    // Remove a row (Inspect's exports), beside Add.
    Remove(R.drawable.ic_remove),
    // A board's layout grids and the page's guides ("Show guides").
    LayoutGuides(R.drawable.ic_grid),
    Keyboard(R.drawable.ic_keyboard),
    Star(R.drawable.ic_star),
    Printer(R.drawable.ic_printer),
    Offline(R.drawable.ic_download_circle), NoConnection(R.drawable.ic_cloud_off),
    // Penpot's shape icons, for the Inspect mode's layers (`util/shape_icon.cljs`).
    FlexHorizontal(R.drawable.ic_flex_horizontal), FlexVertical(R.drawable.ic_flex_vertical),
    FlexGrid(R.drawable.ic_flex_grid), Variant(R.drawable.ic_variant),
    ComponentCopy(R.drawable.ic_component_copy), Rectangle(R.drawable.ic_rectangle),
    Ellipse(R.drawable.ic_ellipse), Path(R.drawable.ic_path), Mask(R.drawable.ic_mask),
    Group(R.drawable.ic_group), BooleanDifference(R.drawable.ic_boolean_difference),
    BooleanExclude(R.drawable.ic_boolean_exclude), BooleanIntersection(R.drawable.ic_boolean_intersection),
    BooleanUnion(R.drawable.ic_boolean_union);

    companion object {
        /** Inline, toolbar and row icons. */
        val defaultSize: Dp = 18.dp
    }
}

/** An icon at an explicit size (the vectors don't follow the text size), tinted like text. */
@Composable
fun PenpotIcon(
    icon: AppIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = AppIcon.defaultSize,
    tint: Color = LocalContentColor.current,
) {
    Icon(painterResource(icon.res), contentDescription, modifier.size(size), tint)
}
