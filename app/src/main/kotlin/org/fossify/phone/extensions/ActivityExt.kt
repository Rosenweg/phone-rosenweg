package org.fossify.phone.extensions

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import org.fossify.commons.extensions.isPackageInstalled
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.extensions.launchViewContactIntent
import org.fossify.commons.helpers.CONTACT_ID
import org.fossify.commons.helpers.FIRST_CONTACT_ID
import org.fossify.commons.helpers.IS_PRIVATE
import org.fossify.commons.helpers.ON_CLICK_CALL_CONTACT
import org.fossify.commons.helpers.ON_CLICK_VIEW_CONTACT
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.activities.SimpleActivity

fun SimpleActivity.handleGenericContactClick(contact: Contact) {
    // Rosenweg 1.14: Eintraege des Rosenweg-Verzeichnisses haben keine Kontaktseite - immer anrufen
    if (org.fossify.phone.helpers.RosenwegVerzeichnis.istRosenweg(contact)) {
        startCallWithConfirmationCheck(contact)
        return
    }
    when (config.onContactClick) {
        ON_CLICK_CALL_CONTACT -> startCallWithConfirmationCheck(contact)
        ON_CLICK_VIEW_CONTACT -> startContactDetailsIntent(contact)
    }
}

fun SimpleActivity.launchCreateNewContactIntent() {
    // Rosenweg: auf privaten Handys in Rosenweg Kontakte (speichert nur in die Nextcloud); fehlt die
    // App, zur Installation auffordern (Entscheid Stefan 20.12.2026)
    if (org.fossify.phone.helpers.NurNextcloud.auffordernFallsNoetig(this)) return
    launchActivityIntent(org.fossify.phone.helpers.NurNextcloud.neuerKontakt(this))
}

// handle private contacts differently, only Simple Contacts Pro can open them
fun Activity.startContactDetailsIntent(contact: Contact) {
    if (org.fossify.phone.helpers.RosenwegVerzeichnis.istRosenweg(contact)) {
        org.fossify.phone.helpers.RosenwegVerzeichnis.zeigen(this, contact) { nummer ->
            (this as? SimpleActivity)?.startCallWithConfirmationCheck(nummer, contact.getNameToDisplay())
        }
        return
    }
    val simpleContacts = "ch.rosenweg4303.contacts"
    val simpleContactsDebug = "org.fossify.contacts.debug"
    val isPrivateContact = contact.rawId > FIRST_CONTACT_ID
            && contact.contactId > FIRST_CONTACT_ID
            && contact.rawId == contact.contactId
            && (isPackageInstalled(simpleContacts) || isPackageInstalled(simpleContactsDebug))
    if (isPrivateContact) {
        Intent().apply {
            action = Intent.ACTION_VIEW
            putExtra(CONTACT_ID, contact.rawId)
            putExtra(IS_PRIVATE, true)
            `package` =
                if (isPackageInstalled(simpleContacts)) simpleContacts else simpleContactsDebug
            setDataAndType(
                ContactsContract.Contacts.CONTENT_LOOKUP_URI,
                "vnd.android.cursor.dir/person"
            )
            launchActivityIntent(this)
        }
    } else {
        ensureBackgroundThread {
            val lookupKey =
                SimpleContactsHelper(this).getContactLookupKey((contact).rawId.toString())
            val publicUri =
                Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey)
            runOnUiThread {
                if (org.fossify.phone.helpers.NurNextcloud.aktiv(this) &&
                    org.fossify.phone.helpers.NurNextcloud.kontakteAppDa(this)
                ) {
                    // Rosenweg: privates Handy - Nextcloud-Kontakt in Rosenweg Kontakte zeigen
                    Intent(ContactsContract.QuickContact.ACTION_QUICK_CONTACT, publicUri).apply {
                        `package` = org.fossify.phone.helpers.NurNextcloud.KONTAKTE_APP
                        launchActivityIntent(this)
                    }
                } else {
                    launchViewContactIntent(publicUri)
                }
            }
        }
    }
}
