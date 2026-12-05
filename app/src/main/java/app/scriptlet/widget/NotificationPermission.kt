package app.scriptlet.widget

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * The only notification this app posts is the animation service's, so the
 * permission is asked when an animation widget is being placed. A refusal
 * changes nothing else: the service runs, its notification is just hidden.
 */
internal fun needsNotificationPermission(sdk: Int, granted: Boolean): Boolean =
    sdk >= Build.VERSION_CODES.TIRAMISU && !granted

internal fun Context.needsNotificationPermission(): Boolean = needsNotificationPermission(
    Build.VERSION.SDK_INT,
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
)
