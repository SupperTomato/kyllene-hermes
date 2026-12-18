package dev.hermeskotlin.android.car4

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection

/**
 * Follows Android Auto's connection for the app's lifetime ([Car4Presence.projecting]): reply notifications are made for
 * the car only while the phone projects to one. Reading the connection asks nothing and starts nothing.
 */
internal fun startCar4Platform(context: Context) {
    Handler(Looper.getMainLooper()).post {
        runCatching {
            CarConnection(context).type.observeForever { type ->
                Car4Presence.projecting(type == CarConnection.CONNECTION_TYPE_PROJECTION)
            }
        }
    }
}
