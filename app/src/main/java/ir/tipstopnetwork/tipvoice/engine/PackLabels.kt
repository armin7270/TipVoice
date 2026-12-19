// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import ir.tipstopnetwork.tipvoice.data.Languages

object PackLabels {
    /** e.g. "English · Russian · Ukrainian". The tr-az pack is shown as
     *  Azerbaijani only: its Istanbul-Turkish half is never offered or
     *  selected anywhere in TipVoice (Armin, 0.1.21); tinyasr has no pure-az
     *  pack, so the file itself cannot change. */
    fun title(pack: ModelPack): String =
        pack.languages.filter { it.code != "tr" }
            .joinToString(" · ") { Languages.find(it.code)?.name ?: it.code }

    fun subtitle(pack: ModelPack): String =
        "${ModelPacks.formatMb(pack.downloadBytes)} download · ${ModelPacks.formatMb(pack.installedBytes)} on the phone"
}
