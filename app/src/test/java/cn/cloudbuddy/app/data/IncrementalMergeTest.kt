package cn.cloudbuddy.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 会话历史增量合并的回归测试——按「轮」对齐。
 *
 * 一轮 = 一条 USER 提问 + 其后所有过程/回答（首个 USER 之前算前导轮）。
 * 核心不变量：
 * 1. 本地消息一条都不能丢——正在输出的轮次、失败留痕都在本地，绝不能被云端快照冲掉；
 * 2. 只补云端真正新增的轮，按云端顺序；同锚点的轮取信息量更大的一版；
 * 3. 跨连接	id 会重新编号，对齐靠 USER 文本锚点而非 [ChatMessage.id]；
 * 4. 执行中的会话：远端快照里正在实时产生的那一轮也要一并同步进来。
 */
class IncrementalMergeTest {

    private fun msg(id: String, role: ChatRole, text: String, toolState: ToolState = ToolState.NONE) =
        ChatMessage(id = id, role = role, text = text, toolState = toolState)

    /** 构造一轮：USER 提问 + 若干回答/过程。 */
    private fun turn(q: String, vararg rest: ChatMessage): List<ChatMessage> =
        listOf(msg("u_$q", ChatRole.USER, q)) + rest

    @Test
    fun `远端无新消息时原样返回本地`() {
        val local = listOf(msg("m0", ChatRole.USER, "你好"), msg("m1", ChatRole.ASSISTANT, "在的"))
        val remote = listOf(msg("m0", ChatRole.USER, "你好"), msg("m1", ChatRole.ASSISTANT, "在的"))
        assertEquals(local, mergeIncrementalMessages(local, remote))
    }

    @Test
    fun `全量10轮本地缓存7轮只补后3轮`() {
        // 用户核心场景：云端 10 轮、本地缓存 7 轮 → 只增量同步后 3 轮，前 7 轮原样。
        val local = (1..7).flatMap { turn("问题$it", msg("a$it", ChatRole.ASSISTANT, "回答$it")) }
        val remote = (1..10).flatMap { turn("问题$it", msg("a$it", ChatRole.ASSISTANT, "回答$it")) }
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(10 * 2, merged.size)
        // 前 7 轮内容不变
        assertEquals("问题1", merged[0].text)
        assertEquals("回答7", merged[13].text)
        // 后 3 轮补齐
        assertEquals("问题8", merged[14].text)
        assertEquals("回答10", merged[19].text)
    }

    @Test
    fun `远端追加新轮时只补新增部分`() {
        val local = turn("你好", msg("m1", ChatRole.ASSISTANT, "在的"))
        val remote = local + turn("再问一句", msg("m3", ChatRole.ASSISTANT, "好的"))
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(4, merged.size)
        assertEquals("再问一句", merged[2].text)
        assertEquals("好的", merged[3].text)
    }

    @Test
    fun `执行中那一轮远端也在时一并同步不重复`() {
        // 本地：第 2 轮正在流式输出（半截）；远端回放：第 2 轮已完整 + 云端又产生的第 3 轮。
        val local = turn("第一轮", msg("a1", ChatRole.ASSISTANT, "回答一")) +
            turn("第二轮", msg("a2", ChatRole.ASSISTANT, "正在输出…"))
        val remote = turn("第一轮", msg("a1", ChatRole.ASSISTANT, "回答一")) +
            turn("第二轮", msg("a2", ChatRole.ASSISTANT, "完整回答二"), msg("t2", ChatRole.TOOL, "工具")) +
            turn("第三轮", msg("a3", ChatRole.ASSISTANT, "回答三"))
        val merged = mergeIncrementalMessages(local, remote)
        // 第二轮取信息量更大的远端版（完整回答+工具），第三轮补进来；第二轮不重复。
        val users = merged.filter { it.role == ChatRole.USER }.map { it.text }
        assertEquals(listOf("第一轮", "第二轮", "第三轮"), users)
        assertEquals("完整回答二", merged[3].text)
    }

    @Test
    fun `同轮本地实时流更靠前时保留本地版`() {
        // 远端回放滞后（半截），本地实时流已输出更多内容 → 取本地版，不被远端冲掉。
        val local = turn("为什么", msg("a1", ChatRole.ASSISTANT, "本地已经输出了很多很多内容"))
        val remote = turn("为什么", msg("a1", ChatRole.ASSISTANT, "远"))
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(2, merged.size)
        assertEquals("本地已经输出了很多很多内容", merged[1].text)
    }

    @Test
    fun `工具状态推进在同一轮内更新不产生重复行`() {
        // 旧实现把 RUNNING→DONE 的状态变化当新消息追加，同一工具调用出现两行。
        // 新实现：同锚点轮取信息量大的远端版（终态工具加权），工具调用仍只有一条。
        // 注意：终态文本可能反而更短（「…」→「✓」），靠 toolState 而非文本长度判胜负。
        val local = turn("查一下", msg("t1", ChatRole.TOOL, "读文件 …", ToolState.RUNNING))
        val remote = turn("查一下", msg("t1", ChatRole.TOOL, "读文件 ✓", ToolState.DONE))
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(2, merged.size)
        assertEquals(1, merged.count { it.role == ChatRole.TOOL })
        assertEquals(ToolState.DONE, merged[1].toolState)
        assertEquals("读文件 ✓", merged[1].text)
    }

    @Test
    fun `id跨连接重新编号仍能按内容正确合并`() {
        // 本地来自旧连接（m0..m1），远端是新连接回放（编号不同但内容相同 + 新增）。
        val local = listOf(msg("m0", ChatRole.USER, "第一轮"), msg("m1", ChatRole.ASSISTANT, "回答一"))
        val remote = listOf(
            msg("x9", ChatRole.USER, "第一轮"),
            msg("x8", ChatRole.ASSISTANT, "回答一"),
            msg("x7", ChatRole.ASSISTANT, "回答二")
        )
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(3, merged.size)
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
        // 不同会话/账号切换：一轮锚点都对不上，绝不能用远端覆盖本地。
        val local = listOf(msg("m0", ChatRole.USER, "本地这条会话"))
        val remote = listOf(msg("m0", ChatRole.USER, "云端另一条会话"), msg("m1", ChatRole.ASSISTANT, "回答"))
        assertEquals(local, mergeIncrementalMessages(local, remote))
    }

    @Test
    fun `本地正在输出而远端快照没有该轮时保留本地`() {
        // 本地刚发出的轮（USER 后尚无回答），远端快照还没回放出来 → 原样保留在尾部。
        val local = turn("第一轮", msg("a1", ChatRole.ASSISTANT, "回答一")) +
            listOf(msg("u2", ChatRole.USER, "刚发出的问题"))
        val remote = turn("第一轮", msg("a1", ChatRole.ASSISTANT, "回答一"))
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(3, merged.size)
        assertEquals("刚发出的问题", merged[2].text)
    }
}
