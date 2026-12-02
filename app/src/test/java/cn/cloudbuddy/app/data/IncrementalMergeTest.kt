package cn.cloudbuddy.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 下拉刷新增量合并的回归测试。
 *
 * 核心不变量：
 * 1. 本地消息一条都不能丢——正在输出的轮次、失败留痕都在本地，绝不能被云端快照冲掉；
 * 2. 只追加云端真正新增的消息，且按云端顺序；
 * 3. 比对必须用内容指纹而不是 [ChatMessage.id]——reducer 每次建连都从 m0 重新编号，
 *    本地与远端的同 id 未必是同一条消息。
 */
class IncrementalMergeTest {

    private fun msg(id: String, role: ChatRole, text: String) =
        ChatMessage(id = id, role = role, text = text)

    @Test
    fun `远端无新消息时原样返回本地`() {
        val local = listOf(msg("m0", ChatRole.USER, "你好"), msg("m1", ChatRole.ASSISTANT, "在的"))
        val remote = listOf(msg("m0", ChatRole.USER, "你好"), msg("m1", ChatRole.ASSISTANT, "在的"))
        assertEquals(local, mergeIncrementalMessages(local, remote))
    }

    @Test
    fun `远端追加新消息时只补新增部分`() {
        val local = listOf(msg("m0", ChatRole.USER, "你好"), msg("m1", ChatRole.ASSISTANT, "在的"))
        val remote = local + listOf(
            msg("m2", ChatRole.USER, "再问一句"),
            msg("m3", ChatRole.ASSISTANT, "好的")
        )
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(4, merged.size)
        assertEquals("你好", merged[0].text)
        assertEquals("再问一句", merged[2].text)
        assertEquals("好的", merged[3].text)
    }

    @Test
    fun `id重新编号错位时仍能按内容正确合并`() {
        // 本地消息来自旧连接（m0..m1），远端是新连接回放（编号 m0..m2 但内容不同）。
        // 若用 id 差集，本地 m1 会被误当成远端 m1 而漏掉真正的新消息。
        val local = listOf(msg("m0", ChatRole.USER, "第一轮"), msg("m1", ChatRole.ASSISTANT, "回答一"))
        val remote = listOf(
            msg("m0", ChatRole.USER, "第一轮"),
            msg("m1", ChatRole.ASSISTANT, "回答一"),
            msg("m2", ChatRole.ASSISTANT, "回答二")
        )
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(3, merged.size)
        // 新增的是远端那条「回答二」，不是按 id 匹配出来的 m2 占位。
        assertEquals("回答二", merged[2].text)
    }

    @Test
    fun `本地为空时直接采用远端`() {
        val remote = listOf(msg("m0", ChatRole.USER, "你好"))
        assertEquals(remote, mergeIncrementalMessages(emptyList(), remote))
    }

    @Test
    fun `远端为空时保留本地`() {
        val local = listOf(msg("m0", ChatRole.USER, "你好"))
        assertEquals(local, mergeIncrementalMessages(local, emptyList()))
    }

    @Test
    fun `完全匹配不上时保守返回本地不整份替换`() {
        // 本地可能是一条正在输出的轮次，远端快照里没有它。此时绝不能用远端覆盖本地。
        val local = listOf(msg("m0", ChatRole.ASSISTANT, "本地正在输出…"))
        val remote = listOf(msg("m0", ChatRole.USER, "云端的历史"), msg("m1", ChatRole.ASSISTANT, "回答"))
        assertEquals(local, mergeIncrementalMessages(local, remote))
    }

    @Test
    fun `指纹相同内容不同角色视为不同消息`() {
        // 同样的文本，USER 与 ASSISTANT 是两条不同消息，不能因文本相同被误判为重复。
        val local = listOf(msg("m0", ChatRole.USER, "同样的话"))
        val remote = listOf(
            msg("m0", ChatRole.USER, "同样的话"),
            msg("m1", ChatRole.ASSISTANT, "同样的话")
        )
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(2, merged.size)
        assertEquals(ChatRole.ASSISTANT, merged[1].role)
    }
}
