package org.fossify.phone.fragments

import android.content.Context
import android.util.AttributeSet
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getColorStateList
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.getProperText
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.R
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.adapters.ContactsAdapter
import org.fossify.phone.databinding.FragmentContactsBinding
import org.fossify.phone.databinding.FragmentLettersLayoutBinding
import org.fossify.phone.extensions.handleGenericContactClick
import org.fossify.phone.extensions.launchCreateNewContactIntent
import org.fossify.phone.extensions.setupWithContacts
import org.fossify.phone.extensions.startContactDetailsIntent
import org.fossify.phone.helpers.AbschnittDekoration
import org.fossify.phone.helpers.NurNextcloud
import org.fossify.phone.helpers.RosenwegVerzeichnis
import org.fossify.phone.interfaces.RefreshItemsListener

class ContactsFragment(context: Context, attributeSet: AttributeSet) : MyViewPagerFragment<MyViewPagerFragment.LettersInnerBinding>(context, attributeSet),
    RefreshItemsListener {
    private lateinit var binding: FragmentLettersLayoutBinding
    private var allContacts = ArrayList<Contact>()
    private var sucheAktiv = false

    override fun onFinishInflate() {
        super.onFinishInflate()
        binding = FragmentLettersLayoutBinding.bind(FragmentContactsBinding.bind(this).contactsFragment)
        innerBinding = LettersInnerBinding(binding)
    }

    override fun setupFragment() {
        val placeholderResId = if (NurNextcloud.darfLesen(context)) {
            R.string.no_contacts_found
        } else {
            R.string.could_not_access_contacts
        }

        binding.fragmentPlaceholder.text = context.getString(placeholderResId)

        val placeholderActionResId = if (NurNextcloud.darfLesen(context)) {
            R.string.create_new_contact
        } else {
            R.string.request_access
        }

        binding.fragmentPlaceholder2.apply {
            text = context.getString(placeholderActionResId)
            underlineText()
            setOnClickListener {
                if (NurNextcloud.darfLesen(context)) {
                    activity?.launchCreateNewContactIntent()
                } else {
                    requestReadContactsPermission()
                }
            }
        }
    }

    override fun setupColors(textColor: Int, primaryColor: Int, properPrimaryColor: Int) {
        binding.apply {
            (fragmentList.adapter as? MyRecyclerViewAdapter)?.updateTextColor(textColor)
            fragmentPlaceholder.setTextColor(textColor)
            fragmentPlaceholder2.setTextColor(properPrimaryColor)

            letterFastscroller.textColor = textColor.getColorStateList()
            letterFastscroller.pressedTextColor = properPrimaryColor
            letterFastscrollerThumb.setupWithFastScroller(letterFastscroller)
            letterFastscrollerThumb.textColor = properPrimaryColor.getContrastColor()
            letterFastscrollerThumb.thumbColor = properPrimaryColor.getColorStateList()
        }
    }

    override fun refreshItems(invalidate: Boolean, callback: (() -> Unit)?) {
        val privateCursor = context?.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        NurNextcloud.kontakte(context) { eigene ->
            // Rosenweg 1.14: privat oben das Rosenweg-Verzeichnis (Anlage), darunter die eigenen Kontakte
            val rosenweg = RosenwegVerzeichnis.kontakte(context)
            val contacts = ArrayList<Contact>(rosenweg.size + eigene.size).apply {
                addAll(rosenweg)
                addAll(eigene)
            }
            allContacts = contacts

            if (NurNextcloud.lokaleZeigen(context, context.baseConfig.ignoredContactSources)) {
                val privateContacts = MyContactsContentProvider.getContacts(context, privateCursor)
                if (privateContacts.isNotEmpty()) {
                    allContacts.addAll(privateContacts)
                    allContacts.sort()
                }
            }
            (activity as MainActivity).cacheContacts()

            activity?.runOnUiThread {
                gotContacts(contacts)
                hinweisSetzen()
                callback?.invoke()
            }
        }
        verzeichnisNachsehen()
    }

    /** Im Hintergrund bei der Anlage nachsehen; bei neuer Fassung die Liste neu aufbauen. */
    private fun verzeichnisNachsehen() {
        val app = context.applicationContext
        if (!RosenwegVerzeichnis.aktiv(app)) return
        ensureBackgroundThread {
            if (RosenwegVerzeichnis.aktualisieren(app)) activity?.runOnUiThread { refreshItems() }
        }
    }

    /** Privat ohne Rosenweg Kontakte: Aufforderung oben, auch wenn das Verzeichnis die Liste fuellt. */
    private fun hinweisSetzen() {
        val fehlt = NurNextcloud.aktiv(context) && !NurNextcloud.kontakteAppDa(context)
        binding.fragmentHinweis.apply {
            beVisibleIf(fehlt && allContacts.isNotEmpty())
            text = NurNextcloud.HOLEN_TEXT
            setOnClickListener { activity?.let { NurNextcloud.kontakteAppHolen(it) } }
        }
    }

    /** Abschnittstitel, wenn Rosenweg-Eintraege und eigene Kontakte zusammen in der Liste stehen. */
    private fun abschnittTitel(pos: Int): String? {
        if (sucheAktiv) return null
        val liste = (binding.fragmentList.adapter as? ContactsAdapter)?.contacts ?: return null
        val k = liste.getOrNull(pos) ?: return null
        val vorher = liste.getOrNull(pos - 1)
        val rosenweg = RosenwegVerzeichnis.istRosenweg(k)
        if (vorher != null && RosenwegVerzeichnis.istRosenweg(vorher) == rosenweg) return null
        if (!liste.any { RosenwegVerzeichnis.istRosenweg(it) }) return null
        return if (rosenweg) "Rosenweg" else "Meine Kontakte"
    }

    private fun gotContacts(contacts: ArrayList<Contact>) {
        setupLetterFastScroller(contacts)
        if (contacts.isEmpty()) {
            binding.apply {
                fragmentPlaceholder.beVisible()
                fragmentPlaceholder2.beVisible()
                fragmentList.beGone()
            }
            leerPrivatErklaeren()
        } else {
            binding.apply {
                fragmentPlaceholder.beGone()
                fragmentPlaceholder2.beGone()
                fragmentList.beVisible()
            }

            if (binding.fragmentList.adapter == null) {
                ContactsAdapter(
                    activity = activity as SimpleActivity,
                    contacts = contacts,
                    recyclerView = binding.fragmentList,
                    refreshItemsListener = this,
                    itemClick = {
                        activity?.handleGenericContactClick(it as Contact)
                    },
                    profileIconClick = {
                        activity?.startContactDetailsIntent(it as Contact)
                    }
                ).apply {
                    binding.fragmentList.adapter = this
                }
                if (NurNextcloud.aktiv(context)) {
                    binding.fragmentList.addItemDecoration(AbschnittDekoration(context, ::abschnittTitel))
                }

                if (context.areSystemAnimationsEnabled) {
                    binding.fragmentList.scheduleLayoutAnimation()
                }
            } else {
                (binding.fragmentList.adapter as ContactsAdapter).updateItems(contacts)
            }
        }
    }

    /**
     * Rosenweg: privates Handy - leere Liste erklaeren (nur Nextcloud-Kontakte; fehlt Rosenweg
     * Kontakte oder die Anmeldung dort?) und den passenden Knopf anbieten.
     */
    private fun leerPrivatErklaeren() {
        if (!NurNextcloud.aktiv(context)) return
        ensureBackgroundThread {
            val z = NurNextcloud.zustand(context)
            activity?.runOnUiThread {
                binding.fragmentPlaceholder.text = NurNextcloud.leerText(z)
                binding.fragmentPlaceholder2.apply {
                    text = NurNextcloud.leerKnopf(z)
                    underlineText()
                    setOnClickListener { activity?.let { NurNextcloud.leerAktion(it, z) } }
                }
            }
        }
    }

    private fun setupLetterFastScroller(contacts: ArrayList<Contact>) {
        binding.letterFastscroller.setupWithContacts(binding.fragmentList, contacts)
    }

    override fun onSearchClosed() {
        sucheAktiv = false
        binding.fragmentPlaceholder.beVisibleIf(allContacts.isEmpty())
        (binding.fragmentList.adapter as? ContactsAdapter)?.updateItems(allContacts)
        setupLetterFastScroller(allContacts)
    }

    override fun onSearchQueryChanged(text: String) {
        val fixedText = text.trim().replace("\\s+".toRegex(), " ")
        sucheAktiv = fixedText.isNotEmpty()
        val shouldNormalize = fixedText.normalizeString() == fixedText
        val filtered = allContacts.filter { contact ->
            getProperText(contact.getNameToDisplay(), shouldNormalize).contains(fixedText, true) ||
                getProperText(contact.nickname, shouldNormalize).contains(fixedText, true) ||
                (fixedText.toLongOrNull() != null && contact.doesContainPhoneNumber(fixedText, true)) ||
                contact.emails.any { it.value.contains(fixedText, true) } ||
                contact.addresses.any { getProperText(it.value, shouldNormalize).contains(fixedText, true) } ||
                contact.IMs.any { it.value.contains(fixedText, true) } ||
                getProperText(contact.notes, shouldNormalize).contains(fixedText, true) ||
                getProperText(contact.organization.company, shouldNormalize).contains(fixedText, true) ||
                getProperText(contact.organization.jobPosition, shouldNormalize).contains(fixedText, true) ||
                contact.websites.any { it.contains(fixedText, true) }
        } as ArrayList

        filtered.sortBy {
            val nameToDisplay = it.getNameToDisplay()
            !getProperText(nameToDisplay, shouldNormalize).startsWith(fixedText, true) && !nameToDisplay.contains(fixedText, true)
        }

        binding.fragmentPlaceholder.beVisibleIf(filtered.isEmpty())
        (binding.fragmentList.adapter as? ContactsAdapter)?.updateItems(filtered, fixedText)
        setupLetterFastScroller(filtered)
    }

    private fun requestReadContactsPermission() {
        activity?.handlePermission(PERMISSION_READ_CONTACTS) {
            if (it) {
                binding.fragmentPlaceholder.text = context.getString(R.string.no_contacts_found)
                binding.fragmentPlaceholder2.text = context.getString(R.string.create_new_contact)
                NurNextcloud.kontakte(context) { contacts ->
                    activity?.runOnUiThread {
                        gotContacts(contacts)
                    }
                }
            }
        }
    }
}
