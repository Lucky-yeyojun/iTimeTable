package com.itimetable.lab

import com.itimetable.lab.integration.ReminderFeedback
import org.junit.Assert.*
import org.junit.Test

class ReminderFeedbackTest {
 @Test fun strengthHasSilentAndFullEndpoints(){
  assertEquals(0,ReminderFeedback.amplitude(-10));assertEquals(0,ReminderFeedback.amplitude(0))
  assertEquals(255,ReminderFeedback.amplitude(100));assertEquals(255,ReminderFeedback.amplitude(140))
 }
 @Test fun waveformHasMatchingLengthsAndSilentGaps(){
  for(level in listOf(1,35,65,100)){
   val timing=ReminderFeedback.timings(level);val amplitudes=ReminderFeedback.amplitudes(level)
   assertEquals(timing.size,amplitudes.size);assertEquals(0,amplitudes[0]);assertEquals(0,amplitudes[2]);assertEquals(0,amplitudes[4])
   assertTrue(amplitudes[1] in 1..255);assertTrue(timing.all {it>=0})
  }
 }
 @Test fun fallbackRhythmChangesMonotonically(){
  assertTrue(ReminderFeedback.timings(20)[1]<ReminderFeedback.timings(80)[1])
 }
}
