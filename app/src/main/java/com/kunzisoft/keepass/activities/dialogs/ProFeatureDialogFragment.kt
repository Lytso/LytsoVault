/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 * Modified 2026 Lytso.
 *
 * This file is part of LytsoVault.
 *
 *  LytsoVault is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  LytsoVault is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with LytsoVault.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.kunzisoft.keepass.activities.dialogs

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.core.text.HtmlCompat
import androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY
import androidx.fragment.app.DialogFragment
import com.kunzisoft.keepass.R

class ProFeatureDialogFragment : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        activity?.let { activity ->
            val builder = AlertDialog.Builder(activity)
            builder.setMessage(
                HtmlCompat.fromHtml(getString(R.string.html_about_contribution), FROM_HTML_MODE_LEGACY)
            )
            builder.setPositiveButton(android.R.string.ok) { _, _ -> dismiss() }
            return builder.create()
        }
        return super.onCreateDialog(savedInstanceState)
    }
}
