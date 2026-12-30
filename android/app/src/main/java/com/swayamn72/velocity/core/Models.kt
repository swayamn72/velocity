package com.swayamn72.velocity.core

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// What the backend sends. The same shapes are described in docs/api.md.

@Serializable
data class Profile(
    val id: String,
    val name: String? = null,
    /** Without the @. Empty until the rider picks one. */
    val username: String? = null,
    val email: String? = null,
    /** Uploaded by the rider. Shown instead of the helmet. */
    val photoId: String? = null,
    val ageConfirmed: Boolean,
    val bikes: List<Bike>,
    val emergencyContacts: List<Contact>,
    /** Reviews the reports of riders. */
    val isModerator: Boolean = false,
) {
    /** Rides need a name and a rider who is 18 or older. */
    val isComplete get() = ageConfirmed && !name.isNullOrEmpty()
}

@Serializable
data class ProfileChanges(
    val name: String? = null,
    val username: String? = null,
    val ageConfirmed: Boolean? = null,
)

@Serializable
data class Bike(
    val id: String,
    val make: String,
    val model: String,
    /** Empty for electric bikes. */
    val engineCc: Int? = null,
) {
    val name get() = "$make $model"
}

@Serializable
data class NewBike(val make: String, val model: String, val engineCc: Int? = null)

@Serializable
data class Contact(val slot: Int, val name: String, val phone: String)

@Serializable
data class Tokens(val accessToken: String, val refreshToken: String)

@Serializable
data class GoogleLoginRequest(val idToken: String, val platform: String)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class Refusal(val error: String)

/** Dates such as `2027-01-10T00:30:00.123Z`. */
object InstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return try {
            OffsetDateTime.parse(text).toInstant()
        } catch (_: DateTimeParseException) {
            throw SerializationException("Not a date: $text")
        }
    }
}
