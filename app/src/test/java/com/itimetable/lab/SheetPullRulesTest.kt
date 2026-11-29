package com.itimetable.lab
import com.itimetable.lab.ui.SheetPullRules
import org.junit.Assert.*
import org.junit.Test
class SheetPullRulesTest {
 @Test fun ordinaryDownwardMovementHasStrongResistance(){assertEquals(22f,SheetPullRules.offset(100f,60f),.01f);assertFalse(SheetPullRules.shouldConfirm(100f,60f))}
 @Test fun strongIntentCrossesSafetyThreshold(){assertFalse(SheetPullRules.shouldConfirm(270f,60f));assertTrue(SheetPullRules.shouldConfirm(280f,60f))}
 @Test fun visualPullIsCappedAndReverseDoesNotMoveAboveTop(){assertEquals(63f,SheetPullRules.offset(10000f,60f),.01f);assertEquals(0f,SheetPullRules.offset(-100f,60f),.01f)}
}
