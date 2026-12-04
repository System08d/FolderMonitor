package foldermonitor;

import java.awt.Color;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.JComponent;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.renderer.category.BarRenderer;
import org.jfree.data.category.DefaultCategoryDataset;

// График 5.1: текущий размер всех выбранных папок, столбцы. «Текущий» = последнее измерение
// в выбранном периоде. Если у папки в периоде измерений нет, показываем 0 (принятое правило).
public class FoldersSizeChart implements ChartView {

    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    @Override
    public String title() {
        return "Размер папок";
    }

    @Override
    public String description() {
        return "Текущий размер выбранных папок, столбцы";
    }

    @Override
    public boolean forSeveralFolders() {
        return true;
    }

    @Override
    public JComponent create(List<FolderHistory> histories, ChartPeriod period) {
        List<String> labels = ChartStyle.shortNames(FolderLabels.of(histories));

        List<String> fullNames = FolderLabels.of(histories);     // в подсказке имена целиком, без сокращений
        List<ChartHoverItems.Tip> tips = new ArrayList<>();
        NumberFormat tipFormat = Fmt.gbFormat(false);

        DefaultCategoryDataset dataset = new DefaultCategoryDataset();
        boolean anyData = false;
        for (int i = 0; i < histories.size(); i++) {
            List<Measurement> rows = histories.get(i).root(period);
            double gb = 0;
            String when = "нет измерений в периоде";
            if (!rows.isEmpty()) {
                Measurement last = rows.get(rows.size() - 1);
                gb = Fmt.gbValue(last.sizeBytes());
                when = "на " + WHEN.format(last.time());
                anyData = true;
            }
            dataset.addValue(gb, "Размер, ГБ", labels.get(i));
            Color color = ChartStyle.sliceColor(i);
            tips.add(new ChartHoverItems.Tip(fullNames.get(i), tipFormat.format(gb) + " ГБ", when, color));
        }
        if (!anyData) {
            return ChartStyle.message("За выбранный период нет измерений ни у одной папки");
        }

        JFreeChart chart = ChartFactory.createBarChart(null, null, null, dataset,
                PlotOrientation.VERTICAL, false, true, false);
        ChartStyle.apply(chart);
        CategoryPlot plot = chart.getCategoryPlot();

        // цвет папки: по её номеру в выборе, одинаковый на всех графиках группы 5
        BarRenderer renderer = ChartStyle.barRenderer(ChartStyle::sliceColor);
        ChartStyle.barLabels(renderer, Fmt.gbFormat(false), " ГБ");
        plot.setRenderer(renderer);

        NumberAxis y = (NumberAxis) plot.getRangeAxis();
        y.setStandardTickUnits(NumberAxis.createStandardTickUnits(RU));
        y.setLabel("ГБ");

        org.jfree.chart.ChartPanel panel = ChartStyle.panel(chart);
        ChartHoverItems.attachBars(panel, tips);
        return ChartStyle.withCaption("Размер на последнее измерение в периоде", panel);
    }
}
