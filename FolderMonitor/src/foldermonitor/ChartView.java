package foldermonitor;

import java.util.List;
import javax.swing.JComponent;

// Общий интерфейс графика. Каждый график — отдельный класс, который его реализует.
// Чтобы добавить новый график, достаточно написать класс и внести его в ChartRegistry.
public interface ChartView {

    // Название в списке графиков и в заголовке
    String title();

    // Одна короткая строка под названием на экране выбора
    String description();

    // false = график по одной папке; true = сравнение нескольких (группа 5)
    boolean forSeveralFolders();

    // Строит компонент с графиком. Вызывается в потоке окна; данные уже прочитаны.
    JComponent create(List<FolderHistory> histories, ChartPeriod period);

    // Тот же график в режиме МИНИАТЮРЫ: без подписей осей, легенды, подсказок и поясняющих строк.
    // Рисуется теми же данными и тем же кодом, что и обычный (отдельных классов для миниатюр нет),
    // реагировать на мышь не умеет: клики и наведение обрабатывает карточка, в которую его вставят.
    // Возвращает null, если показывать нечего (нет измерений, мало данных, нет подходящих подпапок):
    // карточка тогда показывает "Нет данных". Вызывать в потоке окна, как и create.
    default JComponent createCompact(List<FolderHistory> histories, ChartPeriod period) {
        return ChartStyle.buildCompact(() -> create(histories, period));
    }
}
