package app.lumiere.android.api

import org.json.JSONObject

// What plays, moved from one device to another by way of the Mac. A server from before it answers 404.

/** Another device of this account's. [kind]: "phone", "tv" or "headset", and empty until Lumiere has been open there. */
class OtherDevice(val id: String, val name: String, val kind: String, val isOpen: Boolean)

/** Something sent here to go on with, [position] seconds in. [from] and [kind]: the device it comes from. */
class Arrival(val id: String, val item: String, val position: Double, val from: String, val kind: String)

/** What became of what was sent: Lumiere [isOpen] there, and it was [taken]. */
class Sent(val isOpen: Boolean, val taken: Boolean)

suspend fun Server.otherDevices(): List<OtherDevice> = json("Lumiere/Continue").getJSONArray("Devices").let { all ->
    List(all.length()) { all.getJSONObject(it) }.map { OtherDevice(it.getString("Id"), it.getString("Name"), it.optString("Kind"), it.optBoolean("Open")) }
}

/** Held by the Mac for a few seconds, until it is taken there. */
suspend fun Server.sendOn(to: OtherDevice, item: String, position: Double): Sent =
    JSONObject(post("Lumiere/Continue", JSONObject().put("To", to.id).put("Item", item).put("Position", position)))
        .let { Sent(it.optBoolean("Open"), it.optBoolean("Taken")) }

/** Held open until something is sent here, or [wait] seconds. [seen]: the one that is being asked about already. */
suspend fun Server.arrival(kind: String, seen: String?, wait: Int = 25): Arrival? =
    get("Lumiere/Continue/Waiting", mapOf("kind" to kind, "seen" to seen, "wait" to "$wait")).takeIf { it.isNotBlank() }?.let(::JSONObject)
        ?.let { Arrival(it.getString("Id"), it.getString("Item"), it.optDouble("Position", 0.0), it.optString("From"), it.optString("Kind")) }

suspend fun Server.answer(arrival: Arrival, taken: Boolean) {
    delete("Lumiere/Continue/${arrival.id}", mapOf("taken" to if (taken) "1" else "0"))
}
