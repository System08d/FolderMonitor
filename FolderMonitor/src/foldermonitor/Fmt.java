package foldermonitor;

import java.text.FieldPosition;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.Locale;

// Форматирование чисел для экрана. ЕДИНСТВЕННОЕ место, где решается, как показывать размер:
// все экраны, подписи, карточки, легенды и подсказки берут текст размера отсюда.
//
// Правило размера в ГБ (запятая как разделитель, независимо от языка Windows):
//   • обычно одна цифра после запятой: 9,4
//   • точный ноль: 0,0
//   • не ноль, но при одной цифре получился бы 0,0: две цифры (0,04), если и их мало, то три (0,003)
//   • меньше 0,001 ГБ: "< 0,001" (у прироста с отрицательным знаком: "> -0,001")
//   • у прироста знак всегда: +0,04 / -0,02
// Чтобы изменить правило, достаточно поправить метод gbText ниже.
public final class Fmt {

    private static final double BYTES_IN_GB = 1024.0 * 1024.0 * 1024.0;
    private static final double MIN_SHOWN_GB = 0.001;     // меньше этого пишем "< 0,001"

    private Fmt() { }

    // Размер в гигабайтах как число (для осей и рядов графиков). Единственное место с константой ГБ.
    public static double gbValue(long bytes) {
        return bytes / BYTES_IN_GB;
    }

    // "9,4"
    public static String gbNumber(long bytes) {
        return gbText(bytes / BYTES_IN_GB, false);
    }

    // "9,4 ГБ"
    public static String gb(long bytes) {
        return gbNumber(bytes) + " ГБ";
    }

    // Размер, уже выраженный в гигабайтах (сумма долей на диаграмме): "9,4 ГБ"
    public static String gbText(double gb) {
        return gbText(gb, false) + " ГБ";
    }

    // "+0,4 ГБ" / "-1,2 ГБ" / "0,0 ГБ" (точный ноль без знака)
    public static String deltaGb(long deltaBytes) {
        return gbText(deltaBytes / BYTES_IN_GB, true) + " ГБ";
    }

    // "9,4" для числа, уже выраженного в гигабайтах (без единицы; единицу рисуют отдельно)
    public static String gbDigits(double gb) {
        return gbText(gb, false);
    }

    // Формат для подписей и подсказок JFreeChart (значение уже в ГБ). signed: показывать "+" и "-".
    public static NumberFormat gbFormat(boolean signed) {
        return new GbFormat(signed);
    }

    // "12 345"
    public static String count(long value) {
        return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
    }

    // Само правило. Возвращает число без единицы.
    static String gbText(double gb, boolean signed) {
        if (gb == 0) {
            return "0,0";
        }
        double abs = Math.abs(gb);
        if (abs < MIN_SHOWN_GB) {
            if (signed && gb < 0) {
                return "> -0,001";
            }
            return "< 0,001";
        }
        int digits = Math.round(abs * 10) > 0 ? 1 : Math.round(abs * 100) > 0 ? 2 : 3;
        String number = String.format(Locale.ROOT, "%." + digits + "f", abs).replace('.', ',');
        if (gb < 0) {
            return "-" + number;
        }
        return signed ? "+" + number : number;
    }

    // Обёртка правила в NumberFormat: JFreeChart принимает только такой тип
    private static final class GbFormat extends NumberFormat {

        private final boolean signed;

        GbFormat(boolean signed) {
            this.signed = signed;
        }

        @Override
        public StringBuffer format(double value, StringBuffer out, FieldPosition pos) {
            return out.append(gbText(value, signed));
        }

        @Override
        public StringBuffer format(long value, StringBuffer out, FieldPosition pos) {
            return format((double) value, out, pos);
        }

        @Override
        public Number parse(String source, ParsePosition pos) {
            return null;        // разбирать текст обратно не нужно
        }
    }
}
