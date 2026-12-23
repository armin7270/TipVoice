// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.audio

/**
 * VAD diagnostic lines (counts/levels only, never dictated content).
 *
 * 0.1.33 root cause: the single VAD line is ~355-380 chars, so raising the
 * live-log cap from 200 to 340 in 0.1.32 still cut it after `threshold=350`
 * and `thresholdPeak` never reached Armin's report. The line is now split
 * into two short lines, each far below the cap, and the cap itself is 512
 * as a safety margin. Regression-tested: every field survives whole.
 */
object VadLog {

    fun lines(stats: EnergyVad.VadStats, trailingSilenceMs: Int, autoStop: Boolean): List<String> {
        val s = stats
        return listOf(
            "endpoint=${s.endpointReason.name.lowercase()} autoStop=$autoStop " +
                "trailingSilenceMs=$trailingSilenceMs speechMs=${s.speechMs} " +
                "silenceMs=${s.silenceMs} trailingActualMs=${s.trailingSilenceActualMs} " +
                "lastSpeechToStopMs=${s.lastSpeechToStopMs} " +
                "requiredSilenceMs=${s.requiredSilenceMs} softTailMs=${s.softTailMs}",
            "blipsIgnored=${s.blipsIgnored} blipMs=${s.blipMs} " +
                "blipPeakRms=${s.blipPeakRms.toInt()} speechResumes=${s.speechResumes} " +
                "eouP=${"%.2f".format(s.eouP)} initialRms=${s.initialRms.toInt()} " +
                "firstSpeechAtMs=${s.firstSpeechAtMs} noiseFloor=${s.noiseFloor.toInt()} " +
                "noiseFloorStart=${s.noiseFloorStart.toInt()} " +
                "noiseFloorPeak=${s.noiseFloorPeak.toInt()} " +
                "threshold=${s.threshold.toInt()} thresholdPeak=${s.thresholdPeak.toInt()}",
            // 0.1.34: why the endpoint required what it required.
            "hintStableWords=${s.hintStableWords} " +
                "hintPartialWords=${s.hintPartialWords} " +
                "speculativeActive=${s.speculativeActive} " +
                "finalPunctuation=${s.finalPunctuation}",
        )
    }
}
