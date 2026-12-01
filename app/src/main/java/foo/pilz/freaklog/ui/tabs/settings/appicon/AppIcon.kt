package foo.pilz.freaklog.ui.tabs.settings.appicon

import androidx.annotation.DrawableRes
import foo.pilz.freaklog.R

enum class AppIcon(
    val displayName: String,
    val description: String,
    val aliasClassName: String,
    @get:DrawableRes val previewIconRes: Int,
    val enabledByDefault: Boolean = false,
) {
  DEFAULT(
      displayName = "Default",
      description = "FreakLog eye",
      aliasClassName = "foo.pilz.freaklog.MainActivityDefault",
      previewIconRes = R.mipmap.ic_launcher,
      enabledByDefault = true,
  ),
  ANODYNE(
      displayName = "Anodyne",
      description = "AnodyneWiki logo",
      aliasClassName = "foo.pilz.freaklog.MainActivityAnodyne",
      previewIconRes = R.mipmap.ic_launcher_anodyne,
  ),
  ANODYNE_YINYANG(
      displayName = "Anodyne monochrome",
      description = "Black & white syringe emblem",
      aliasClassName = "foo.pilz.freaklog.MainActivityAnodyneYinYang",
      previewIconRes = R.mipmap.ic_launcher_anodyne_yinyang,
  ),
}
