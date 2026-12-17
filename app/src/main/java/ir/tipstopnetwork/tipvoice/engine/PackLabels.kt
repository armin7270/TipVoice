// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import ir.tipstopnetwork.tipvoice.data.Languages

object PackLabels {
    /** e.g. "English · Russian · Ukrainian". */
    fun title(pack: ModelPack): String = pack.languages.joinToString(" · ") { Languages.find(it.code)?.name ?: it.code }

    fun subtitle(pack: ModelPack): String =
        "${ModelPacks.formatMb(pack.downloadBytes)} download · ${ModelPacks.formatMb(pack.installedBytes)} on the phone"
}
