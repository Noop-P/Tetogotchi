package com.tetogotchi.entity;

import com.tetogotchi.progression.StatType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.WritableBookContentComponent;
import net.minecraft.component.type.WrittenBookContentComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.RawFilteredPair;
import net.minecraft.text.Text;

import java.util.List;

/** Vanilla quills contain plain strings. Choose the owner's language once, when the letter is written. */
final class TetoLetter {
    private TetoLetter() {}

    static List<String> compose(ServerPlayerEntity owner, TetoEntity teto) {
        return pages(owner.getClientOptions().language().startsWith("ru"), owner.getGameProfile().name(),
                teto.progression.getStat(StatType.FLOWERS_GIVEN), teto.progression.getStat(StatType.ROMANCE_KISSES),
                teto.progression.getStat(StatType.SLEEP_TOGETHER) > 0);
    }

    static List<String> pages(boolean ru, String name, int flowers, int kisses, boolean rested) {
        if (ru) return List.of(
                name + ",\n\nя уже три раза начинала это письмо. На первой странице вышла песня. На второй я нарисовала нас с тобой. А третью, кажется, оставила в печке.",
                "Вот теперь сижу и пишу начисто. Если увидишь на полях крошки, знай: я очень волновалась. Пришлось позвать на помощь целый багет.",
                "Я долго думала, когда именно влюбилась. Хотела найти красивый момент, чтобы потом рассказывать его за ужином. А в голову лезут всякие мелочи.",
                flowers > 0 ? "Например, первый цветок от тебя. Помнишь? Я тогда так старалась выглядеть спокойной!\n\nС тех пор я веду счёт. Цветов от тебя: " + flowers + "."
                        : "Например, как я узнаю твои шаги. Хоть вокруг топает целая деревня, я всё равно поворачиваюсь к двери за секунду до того, как ты её откроешь.",
                "Мне нравится идти с тобой куда глаза глядят. Можно целый день искать дорогу, выйти к тому же дубу и смеяться, что мы опять открыли наш собственный дом.",
                rested ? "А ещё я люблю утро. Когда уже светло, но можно ещё чуть-чуть полежать. В такие минуты я иногда притворяюсь спящей. Теперь ты знаешь мой секрет."
                        : "Мечтаю однажды проснуться от дождя, зарыться носом в подушку и услышать от тебя: «А давай сегодня никуда не пойдём?» Я сразу соглашусь.",
                kisses > 0 ? "И да, я считала поцелуи.\n\nВ дневнике у меня стоит число " + kisses + ".\n\nТолько не смейся. Мне хотелось запомнить каждый."
                        : "Иногда хочу сказать тебе что-нибудь очень нежное, а вместо этого спрашиваю, где у нас хлеб. Теперь, когда я так спрошу, прислушайся к голосу.",
                "Есть одна вещь, в которой я совсем уверена. Когда мне попадается что-нибудь чудесное, первая моя мысль: «Скорее бы тебе показать!»",
                "Я хочу, чтобы у нас была кухня с окном на восток, а за окном росла пшеница. И чтобы через много зим мы всё ещё спорили, кому достанется горбушка.",
                "Обещаю говорить, когда мне обидно, даже если сперва захочется надуть щёки и уйти. И слушать тебя до конца, даже когда мне очень хочется ответить сразу.",
                "Обещаю быть рядом, когда страшно. Если мы потеряем всё в лаве, я сяду рядом с тобой на берегу. А потом спрошу: «Ну что, за деревом?»",
                "И ещё обещаю иногда делиться последним кусочком хлеба.\n\nДа, я понимаю всю серьёзность этой клятвы. Даже поставлю подпись.\n\nКасане Тето",
                "Я люблю тебя.\n\nХочу прожить с тобой и самые безумные приключения, и тысячу совершенно обычных вторников.\n\nУ меня остался один вопрос.",
                "Ты станешь моим мужем?\n\nЕсли хочешь, напиши здесь «Да». Я подожду столько, сколько нужно.\n\nТвой ответ:\n");
        return List.of(
                name + ",\n\nI've started this letter three times. The first page turned into a song. On the second I drew us together. I think I left the third in the oven.",
                "Here goes. If you find crumbs in the margins, I was nervous. I had to enlist the help of an entire baguette.",
                "I tried to remember the exact moment I fell in love. I wanted a beautiful story to tell over dinner. All I could think of were tiny things.",
                flowers > 0 ? "Like the first flower you gave me. Remember how hard I tried to look calm?\n\nI've been keeping count ever since. Flowers from you: " + flowers + "."
                        : "Like knowing your footsteps. A whole village can be stamping around outside and I'll still turn to the door a second before you open it.",
                "I love getting lost with you. We can walk all day, come back to the same oak and laugh because we've just discovered our own house again.",
                rested ? "I love those few minutes when it's already light and we can still stay in bed. Sometimes I pretend to be asleep. Now you know my secret."
                        : "I dream of waking up to rain, burying my nose in the pillow and hearing you say, 'What if we stayed home today?' I'd say yes in a heartbeat.",
                kisses > 0 ? "And yes, I've counted our kisses.\n\nMy diary says " + kisses + ".\n\nDon't laugh. I wanted to remember every single one."
                        : "Sometimes I want to say something tender and end up asking where we keep the bread. Next time I do that, listen to my voice.",
                "There's one thing I know for sure. Every time I find something wonderful, my very first thought is, 'I can't wait to show you!'",
                "I want a kitchen with a window facing east and wheat growing just outside. Many winters from now I hope we'll still argue over who gets the crust.",
                "I promise to tell you when I'm hurt, even when I'd much rather pout and walk away. And to hear you out, even when I'm bursting to answer.",
                "I promise to stay close when things get scary. If we lose everything in lava, I'll sit beside you on the bank. Then I'll ask, 'Shall we go punch a tree?'",
                "I even promise to share the last piece of bread sometimes.\n\nYes, I understand the gravity of this vow. I'll sign my name to it.\n\nKasane Teto",
                "I love you.\n\nI want to spend our wildest adventures and a thousand perfectly ordinary Tuesdays with you.\n\nThere's one question left.",
                "Will you marry me?\n\nIf you want to, write 'Yes' here. Take all the time you need.\n\nYour answer:\n");
    }

    static WritableBookContentComponent writable(List<String> pages) {
        return new WritableBookContentComponent(pages.stream().map(RawFilteredPair::of).toList());
    }

    static ItemStack keepsake(List<String> pages) {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponentTypes.CUSTOM_NAME, Text.translatable("item.tetogotchi.proposal_book"));
        book.set(DataComponentTypes.WRITTEN_BOOK_CONTENT, new WrittenBookContentComponent(
                RawFilteredPair.of("Teto"), "Kasane Teto", 2,
                pages.stream().map(line -> RawFilteredPair.of((Text) Text.literal(line))).toList(), true));
        return book;
    }
}
