package org.fossify.phone.extensions

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.helpers.LICENSE_AUTOFITTEXTVIEW
import org.fossify.commons.helpers.LICENSE_GLIDE
import org.fossify.commons.helpers.LICENSE_INDICATOR_FAST_SCROLL
import org.fossify.commons.models.FAQItem
import org.fossify.phone.BuildConfig
import org.fossify.phone.R

/**
 * Ueber-Seite der App (Lizenzen und FAQ wie bisher). Rosenweg 1.14: aufgerufen aus dem
 * Rosenweg-Abschnitt der Einstellungen (RosenwegEinstellungen.einbinden), nicht mehr aus dem Menue.
 */
fun BaseSimpleActivity.launchAbout() {
    val licenses = LICENSE_GLIDE or LICENSE_INDICATOR_FAST_SCROLL or LICENSE_AUTOFITTEXTVIEW

    val faqItems = arrayListOf(
        FAQItem(R.string.faq_1_title, R.string.faq_1_text),
        FAQItem(R.string.faq_2_title, R.string.faq_2_text),
        FAQItem(R.string.faq_3_title, R.string.faq_3_text),
        FAQItem(org.fossify.commons.R.string.faq_9_title_commons, org.fossify.commons.R.string.faq_9_text_commons)
    )

    if (resources.getBoolean(org.fossify.commons.R.bool.is_google_play_build)) {
        faqItems.add(FAQItem(org.fossify.commons.R.string.faq_2_title_commons, org.fossify.commons.R.string.faq_2_text_commons))
        faqItems.add(FAQItem(org.fossify.commons.R.string.faq_6_title_commons, org.fossify.commons.R.string.faq_6_text_commons))
    }

    startAboutActivity(R.string.app_name, licenses, BuildConfig.VERSION_NAME, faqItems, true)
}
