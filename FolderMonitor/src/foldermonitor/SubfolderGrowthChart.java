package foldermonitor;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.text.NumberFormat;
import java.awt.Color;
import javax.swing.JComponent;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.AxisLocation;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.labels.ItemLabelAnchor;
import org.jfree.chart.labels.ItemLabelPosition;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.renderer.category.BarRenderer;
import org.jfree.chart.ui.TextAnchor;
import org.jfree.data.category.DefaultCategoryDataset;

// График 4.1: рейтинг подпапок по приросту за период. Горизонтальные столбики, сверху тот,
// кто вырос сильнее всех. Рост красится бирюзовым, убыль красным, но знак "+"/"-" есть и в подписи,
// так что цвет не единственный признак.
public class SubfolderGrowthChart implements ChartView {

    private static final int TOP = 10;
    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @Override
    public String title() {
        return "Рейтинг подпапок по приросту";
    }

    @Override
    public String description() {
        return "Какие подпапки выросли сильнее всего за период (топ 10)";
    }

    @Override
    public boolean forSeveralFolders() {
        return false;
    }

    @Override
    public JComponent create(List<FolderHistory> histories, ChartPeriod period) {
        FolderHistory history = histories.get(0);
        List<Measurement> rows = history.root(period);
        if (rows.isEmpty()) {
            return ChartStyle.message("За выбранный период нет измерений");
        }
        if (rows.size() < 2) {
            return ChartStyle.message("Недостаточно данных: нужно минимум 2 измерения за период");
        }
        LocalDateTime from = rows.get(0).time();
        LocalDateTime to = rows.get(rows.size() - 1).time();

        // размеры подпапок (ГБ) в первом и в последнем измерении периода
        Map<String, Double> start = subfolderSizes(history, from);
        Map<String, Double> end = subfolderSizes(history, to);
        List<GrowthMath.NamedValue> ranking = GrowthMath.ranking(start, end);
        if (ranking.isEmpty()) {
            return ChartStyle.message("В измерениях за период нет подпапок крупнее порога");
        }
        if (ranking.size() > TOP) {
            ranking = ranking.subList(0, TOP);
        }

        List<String> names = new ArrayList<>();
        for (GrowthMath.NamedValue v : ranking) {
            names.add(v.name());
        }
        List<String> shown = ChartStyle.shortNames(names);

        DefaultCategoryDataset dataset = new DefaultCategoryDataset();
        for (int i = 0; i < ranking.size(); i++) {
            dataset.addValue(ranking.get(i).value(), "Прирост, ГБ", shown.get(i));
        }

        JFreeChart chart = ChartFactory.createBarChart(null, null, null, dataset,
                PlotOrientation.HORIZONTAL, false, true, false);
        ChartStyle.apply(chart);
        CategoryPlot plot = chart.getCategoryPlot();

        // Красный только у настоящей убыли; знак "-" стоит и в подписи (формат из Fmt)
        final List<GrowthMath.NamedValue> items = ranking;
        BarRenderer renderer = ChartStyle.barRenderer(
                i -> items.get(i).value() >= 0 ? Theme.ACCENT : Theme.WARN);
        ChartStyle.barLabels(renderer, Fmt.gbFormat(true), " ГБ");
        // В горизонтальном графике подпись по умолчанию оказывается НАД столбиком. Ставим её у конца
        // столбика: справа у положительного, слева у отрицательного.
        renderer.setSeriesPositiveItemLabelPosition(0,
                new ItemLabelPosition(ItemLabelAnchor.OUTSIDE3, TextAnchor.CENTER_LEFT));
        renderer.setSeriesNegativeItemLabelPosition(0,
                new ItemLabelPosition(ItemLabelAnchor.OUTSIDE9, TextAnchor.CENTER_RIGHT));
        plot.setRenderer(renderer);
        plot.setRangeAxisLocation(AxisLocation.BOTTOM_OR_LEFT);   // шкала внизу, как у обычных графиков

        NumberAxis y = (NumberAxis) plot.getRangeAxis();
        y.setStandardTickUnits(NumberAxis.createStandardTickUnits(RU));
        y.setLabel("Прирост, ГБ");
        y.setUpperMargin(0.12);      // место справа под подпись самого длинного столбика
        y.setLowerMargin(0.12);      // и слева под подпись отрицательного

        // подсказка при наведении: полное имя подпапки и точный прирост (знак "+"/"-" и формат как в подписи)
        NumberFormat tipFormat = Fmt.gbFormat(true);
        List<ChartHoverItems.Tip> tips = new ArrayList<>();
        for (GrowthMath.NamedValue v : items) {
            Color color = v.value() >= 0 ? Theme.ACCENT : Theme.WARN;
            tips.add(new ChartHoverItems.Tip(v.name(), tipFormat.format(v.value()) + " ГБ", "", color));
        }
        org.jfree.chart.ChartPanel panel = ChartStyle.panel(chart);
        ChartHoverItems.attachBars(panel, tips);

        return ChartStyle.withCaption("Прирост с " + DATE_TIME.format(from) + " по "
                + DATE_TIME.format(to) + ". Подпапка, которой нет в измерении, считается как 0.",
                panel);
    }

    // Подпапки одного прохода (строки с тем же временем, что у строки самой папки): имя → размер в ГБ
    private static Map<String, Double> subfolderSizes(FolderHistory history, LocalDateTime time) {
        Map<String, Double> result = new HashMap<>();
        for (Measurement m : history.rows()) {
            if (!m.isFolderItself() && m.time().equals(time)) {
                result.put(m.name(), Fmt.gbValue(m.sizeBytes()));
            }
        }
        return result;
    }
}