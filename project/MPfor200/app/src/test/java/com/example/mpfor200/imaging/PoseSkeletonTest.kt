package com.example.mpfor200.imaging

import com.example.mpfor200.imaging.pose.*
import org.junit.Assert.*
import org.junit.Test

class PoseSkeletonTest {
    @Test fun everyPoseHasFiveDistinctViewsAndFitsItsBounds() {
        val poses = PoseLibrary.all
        assertEquals(98, poses.size)
        assertEquals(10, PoseLibrary.groups.size)
        assertEquals(25, poses.count { it.upperOnly })
        assertEquals(poses.size, poses.distinctBy { it.name }.size)
        val allViews = mutableSetOf<List<Bone>>()
        for (pose in poses) for (view in PoseView.entries) {
            val d = PoseSkeleton.project(pose, view, false)
            assertTrue("重复的动作或角度：${pose.name} $view", allViews.add(d.bones))
            assertEquals(if (pose.upperOnly) 6 else 10, d.bones.count { it.part == Part.JOINT })
            assertEquals(1, d.bones.count { it.part == Part.HEAD })
            assertTrue(d.right - d.left > 15f && d.bottom - d.top > 15f)
            assertTrue(d.eyes.x in d.left..d.right && d.eyes.y in d.top..d.bottom)
            for (b in d.bones) {
                assertTrue(b.a.x in d.left..d.right && b.b.x in d.left..d.right)
                assertTrue(b.a.y in d.top..d.bottom && b.b.y in d.top..d.bottom)
                assertTrue(b.a.z.isFinite() && b.b.z.isFinite())
                assertTrue(b.from in 0.1f..35f && b.to in 0.1f..35f)
            }
        }
        assertEquals(490, allViews.size)
    }

    @Test fun savedPresetsRestoreTheActionViewAndMirrorWithoutIndexes() {
        val keys = mutableSetOf<String>()
        for (pose in PoseLibrary.all) for (view in PoseView.entries) for (mirror in listOf(true, false)) {
            val preset = PosePreset(pose, view, mirror)
            assertTrue(keys.add(preset.key))
            assertEquals(preset, PosePreset.fromKey(preset.key))
            assertTrue(preset.prompt().contains(view.title))
            assertEquals(mirror, preset.prompt().contains("已镜像"))
        }
        assertEquals(980, keys.size)
        assertNull(PosePreset.fromKey("v1|未知|SIDE|1"))
        assertNull(PosePreset.fromKey("broken"))
    }

    @Test fun mirroringChangesOnlyTheScreenHorizontalAxis() {
        for (pose in PoseLibrary.all) for (view in PoseView.entries) {
            val a = PoseSkeleton.project(pose, view, false)
            val b = PoseSkeleton.project(pose, view, true)
            assertEquals(-a.right, b.left, 0.0001f)
            assertEquals(a.top, b.top, 0.0001f)
            assertEquals(-a.eyes.x, b.eyes.x, 0.0001f)
            for ((before, after) in a.bones.zip(b.bones)) {
                assertEquals(before.a.copy(x = -before.a.x), after.a)
                assertEquals(before.b.copy(x = -before.b.x), after.b)
            }
        }
    }
}
