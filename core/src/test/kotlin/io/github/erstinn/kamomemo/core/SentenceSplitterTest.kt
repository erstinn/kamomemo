package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import org.junit.Assert.assertEquals
import org.junit.Test

class SentenceSplitterTest {
    private fun check(text: String, vararg expected: String) = assertEquals(expected.toList(), SentenceSplitter.split(text))

    @Test
    fun `splits on Japanese terminators`() =
        check("吾輩は猫である。名前はまだ無い！本当？はい", "吾輩は猫である。", "名前はまだ無い！", "本当？", "はい")

    @Test
    fun `splits on real newlines`() = check("お知らせ\n本日は休業です。\n\n店長", "お知らせ", "本日は休業です。", "店長")

    @Test
    fun `runs of terminators stay together`() = check("えっ！？本当に？！すごい!!", "えっ！？", "本当に？！", "すごい!!")

    @Test
    fun `closing brackets stay with their sentence`() =
        check("「もう帰ろう。」彼は立ち上がった。", "「もう帰ろう。」", "彼は立ち上がった。")

    @Test
    fun `a quotation followed by to is one sentence`() =
        check("彼は「行きます。」と言った。それだけだ。", "彼は「行きます。」と言った。", "それだけだ。")

    @Test
    fun `ascii question marks in a link are not sentence ends`() =
        check("詳しくはhttps://example.jp/?q=1をご覧ください。以上", "詳しくはhttps://example.jp/?q=1をご覧ください。", "以上")

    @Test
    fun `lines with only symbols are dropped`() = check("＊＊＊\n。\n始めます。", "始めます。")

    @Test
    fun `decimal points and commas do not split`() = check("金利は年3.5%で、変動します。", "金利は年3.5%で、変動します。")
}
