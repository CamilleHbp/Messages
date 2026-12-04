package com.anindra.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardPlanTest {

    private fun msg(
        mediaType: String = "text",
        mediaUri: String = ""
    ) = Message(1L, 2L, "caption", 3L, false, "received", mediaType, mediaUri)

    @Test
    fun textMessageForwardsAsSms() {
        val plan = ForwardPlan.forSelection(msg(), "hello").single()
        assertTrue(plan is ForwardPlan.Sms)
        assertEquals("hello", (plan as ForwardPlan.Sms).body)
    }

    @Test
    fun imageMessageForwardsAsMmsCarryingTheAttachment() {
        val plan = ForwardPlan.forSelection(msg("image", "content://media/42"), "caption").single()
        assertTrue(plan is ForwardPlan.Mms)
        plan as ForwardPlan.Mms
        assertEquals(listOf("content://media/42"), plan.mediaUris)
        assertEquals("caption", plan.caption)
    }

    @Test
    fun imageWithoutAUriFallsBackToSms() {
        val plan = ForwardPlan.forSelection(msg("image", ""), "caption").single()
        assertTrue(plan is ForwardPlan.Sms)
    }

    @Test
    fun nonImageMediaForwardsAsSms() {
        val plan = ForwardPlan.forSelection(msg("voice", "content://voice/7"), "hi").single()
        assertTrue(plan is ForwardPlan.Sms)
    }

    @Test
    fun anImageWithNoCaptionStillForwardsAsMms() {
        val plan = ForwardPlan.forSelection(msg("image", "content://media/42"), "").single()
        assertTrue(plan is ForwardPlan.Mms)
        assertEquals("", (plan as ForwardPlan.Mms).caption)
    }
}
