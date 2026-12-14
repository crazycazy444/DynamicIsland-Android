package com.example.dynamicisland

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-logic tests. Run with: gradle test */
class ParseTest {

    @Test
    fun durationFormat() {
        assertEquals("0:05", Parse.fmtDuration(5_000, false))
        assertEquals("1:05", Parse.fmtDuration(65_000, false))
        assertEquals("1:00:00", Parse.fmtDuration(3_600_000, false))
        assertEquals("0:02", Parse.fmtDuration(1_001, true)) // rounds up for countdowns
        assertEquals("0:00", Parse.fmtDuration(-5, true))
    }

    @Test
    fun quietWindowCrossesMidnight() {
        assertTrue(Parse.inWindow(23 * 60, 22 * 60, 7 * 60))
        assertTrue(Parse.inWindow(3 * 60, 22 * 60, 7 * 60))
        assertFalse(Parse.inWindow(12 * 60, 22 * 60, 7 * 60))
        assertTrue(Parse.inWindow(10 * 60, 9 * 60, 17 * 60))
        assertFalse(Parse.inWindow(17 * 60, 9 * 60, 17 * 60))
    }

    @Test
    fun minutesUntil() {
        assertEquals(60, Parse.minutesUntil(8 * 60, 9 * 60))
        assertEquals(1380, Parse.minutesUntil(10 * 60, 9 * 60))
        assertEquals(0, Parse.minutesUntil(9 * 60, 9 * 60))
    }

    @Test
    fun sensitiveTextIsDetected() {
        assertTrue(Parse.looksSensitive("Your OTP is 482913"))
        assertTrue(Parse.looksSensitive("password: hunter2"))
        assertTrue(Parse.looksSensitive("4111 1111 1111 1111"))
        assertTrue(Parse.looksSensitive("482913 is your verification code"))
        assertFalse(Parse.looksSensitive("See you at 6 for dinner"))
    }

    @Test
    fun mpesaConfirmedPayment() {
        val msg = "QJK1ABC2XY Confirmed. Ksh1,500.00 sent to JOHN DOE 0712345678 on 14/12/26 at 9:30 AM."
        assertTrue(Parse.isMpesa(msg))
        val p = Parse.parsePayment(msg)
        assertNotNull(p)
        assertEquals("KSh 1,500.00", p!!.amount)
        assertEquals(Parse.PayState.CONFIRMED, p.state)
        assertEquals("Sent", p.direction)
    }

    @Test
    fun paymentIsNotCalledConfirmedWithoutTheWord() {
        val p = Parse.parsePayment("M-PESA: You are about to send Ksh 200 to JANE")
        assertNotNull(p)
        assertEquals(Parse.PayState.UNCONFIRMED, p!!.state)
    }

    @Test
    fun failedPaymentIsMarkedFailed() {
        val p = Parse.parsePayment("M-PESA: Transaction failed. Insufficient funds. Ksh 500")
        assertNotNull(p)
        assertEquals(Parse.PayState.FAILED, p!!.state)
    }

    @Test
    fun paymentWithAnOtpIsNeverShown() {
        assertNull(Parse.parsePayment("M-PESA verification code 123456, do not share"))
    }

    @Test
    fun amountParsing() {
        assertEquals("KSh 250", Parse.parseAmount("Paid KES 250 to shop"))
        assertEquals("KSh 12.50", Parse.parseAmount("Ksh12.50 received"))
        assertNull(Parse.parseAmount("no money here"))
    }

    @Test
    fun navigationParsing() {
        val n = Parse.parseNav("400 m", "Turn left onto Ngong Road, ETA 14:25")
        assertEquals("400 m", n.distance)
        assertEquals("14:25", n.eta)
        assertTrue(n.instruction.startsWith("Turn left"))
    }

    @Test
    fun recordingDetection() {
        assertTrue(Parse.looksLikeRecording("Screen recorder", "Recording screen"))
        assertTrue(Parse.looksLikeRecording("Screen recording", ""))
        assertFalse(Parse.looksLikeRecording("Voice memo", "Recording audio"))
    }

    @Test
    fun voiceTimer() {
        val c = Parse.parseVoice("Start a 10-minute timer")
        assertTrue(c is Parse.Cmd.Timer)
        assertEquals(600_000L, (c as Parse.Cmd.Timer).ms)
        val w = Parse.parseVoice("set a timer for five minutes")
        assertEquals(300_000L, (w as Parse.Cmd.Timer).ms)
    }

    @Test
    fun voiceReminderKeepsLabel() {
        val c = Parse.parseVoice("remind me to call Sam in 20 minutes") as Parse.Cmd.Timer
        assertEquals(1_200_000L, c.ms)
        assertEquals("call sam", c.label)
    }

    @Test
    fun voiceOtherCommands() {
        assertTrue(Parse.parseVoice("Open Spotify") is Parse.Cmd.Open)
        assertEquals("spotify", (Parse.parseVoice("Open Spotify") as Parse.Cmd.Open).app)
        assertTrue(Parse.parseVoice("Show my battery") is Parse.Cmd.Battery)
        assertTrue(Parse.parseVoice("Start stopwatch") is Parse.Cmd.StopwatchStart)
        assertTrue(Parse.parseVoice("stop the stopwatch") is Parse.Cmd.StopwatchStop)
        assertTrue((Parse.parseVoice("Activate focus mode") as Parse.Cmd.Focus).on)
        assertFalse((Parse.parseVoice("stop focus mode") as Parse.Cmd.Focus).on)
        assertEquals("buy milk", (Parse.parseVoice("note buy milk") as Parse.Cmd.Note).text)
        assertTrue(Parse.parseVoice("blah blah") is Parse.Cmd.Unknown)
    }

    @Test
    fun weatherCodes() {
        assertEquals("Clear", Parse.weatherText(0))
        assertEquals("Thunderstorm", Parse.weatherText(95))
        assertTrue(Parse.isRainy(63))
        assertFalse(Parse.isRainy(3))
    }
}
