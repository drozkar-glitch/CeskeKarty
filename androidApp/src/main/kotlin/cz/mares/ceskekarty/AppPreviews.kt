package cz.mares.ceskekarty

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

@Preview(
    name = "CeskeKarty Light",
    widthDp = 412,
    heightDp = 915,
    showBackground = true
)
@Composable
fun AppLightPreview() {
    App()
}

@Preview(
    name = "CeskeKarty Dark",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun AppDarkPreview() {
    App()
}
