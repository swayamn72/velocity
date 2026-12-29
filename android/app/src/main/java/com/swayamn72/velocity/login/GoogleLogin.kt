package com.swayamn72.velocity.login

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.swayamn72.velocity.BuildConfig
import com.swayamn72.velocity.core.RiderError

object GoogleLogin {
    /**
     * Shows Google's own window. The app never sees the password. Returns nothing if the rider
     * closes it.
     */
    suspend fun idToken(activity: Context): String? {
        val google = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_SERVER_CLIENT_ID).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(google).build()
        try {
            val answer = CredentialManager.create(activity).getCredential(activity, request)
            return GoogleIdTokenCredential.createFrom(answer.credential.data).idToken
        } catch (error: GetCredentialCancellationException) {
            // Google also answers this way when it doesn't know the app's signing key.
            if (error.message.orEmpty().contains("[16]")) throw notSetUp
            return null
        } catch (_: NoCredentialException) {
            throw RiderError("Add a Google account in this phone's settings, then try again.")
        } catch (_: GetCredentialException) {
            throw RiderError("Google login didn't work. Check your internet, then try again.")
        }
    }

    private val notSetUp get() = RiderError("Google login isn't set up for this version of the app.")
}
