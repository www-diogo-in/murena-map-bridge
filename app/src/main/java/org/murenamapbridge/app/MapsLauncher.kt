package org.murenamapbridge.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

object MapsLauncher {

    fun openInMurenaMaps(context: Context, target: ParsedMapTarget) {
        val label = target.label?.takeIf { it.isNotBlank() }
        val geoUri = when {
            target.hasCoordinates && label != null -> {
                Uri.parse("geo:${target.latitude},${target.longitude}?q=${target.latitude},${target.longitude}(${Uri.encode(label)})")
            }
            target.hasCoordinates -> {
                Uri.parse("geo:${target.latitude},${target.longitude}?q=${target.latitude},${target.longitude}")
            }
            label != null -> {
                Uri.parse("geo:0,0?q=${Uri.encode(label)}")
            }
            else -> return
        }

        val intent = Intent(Intent.ACTION_VIEW, geoUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val pm = context.packageManager
        val magicEarthPackage = "com.generalmagic.magic"
        if (pm.getLaunchIntentForPackage(magicEarthPackage) != null) {
            intent.setPackage(magicEarthPackage)
        }

        runCatching {
            context.startActivity(intent)
        }.onFailure {
            intent.setPackage(null)
            runCatching {
                context.startActivity(Intent.createChooser(intent, "Open in Maps"))
            }.onFailure {
                Toast.makeText(context, "No compatible Maps app found", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
