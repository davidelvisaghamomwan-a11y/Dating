package com.example.data

import com.example.model.PublicProfile

/**
 * Decides whether profile bootstrap may write to Firestore.
 *
 * The dashboard profile streams emit `null` on every (re)subscription; a null snapshot is therefore
 * not proof that the account has no profile. When the snapshot is null but the server still holds a
 * document, bootstrap must do nothing: writing registration defaults would replace saved bio,
 * gender, picture and completion state.
 */
object ProfileBootstrapGuard {

    fun shouldWrite(existingProfile: PublicProfile?, profileExistsOnServer: Boolean): Boolean {
        if (existingProfile != null) return true
        return !profileExistsOnServer
    }
}
