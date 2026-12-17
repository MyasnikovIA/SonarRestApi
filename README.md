# SonarRestApi / Sonar GUI

Автономный **Swing-клиент для SonarQube**, который позволяет просматривать, фильтровать, размечать и выгружать замечания SonarQube напрямую — без промежуточного сервера, с интеграцией в Jira и AI-обработкой через Ollama.

## Зачем этот проект был создан

SonarQube хорош как анализатор, но его веб-интерфейс плохо приспособлен для **массовой корпоративной работы** с замечаниями:

- **Нельзя массово разметить** сотни issues (accept / false-positive / wontfix) с комментариями и тегами за один сеанс.
- **Нельзя выгрузить** замечания в удобном для команды виде — в Jira, Confluence, Markdown для LLM, HTML по файлам/командам, сводки по проектам.
- **Нет привязки** файлов SonarQube к отделам и модулям компании (у нас — `team_mapping.csv`, `product_mapping.csv`).
- **Нет автоматического создания задач в Jira** по каждой группе (проект × качество × критичность) с эпиками.
- **Нет AI-помощи**: разбор замечания, предложение статуса, тегов и комментария через локальную LLM (Ollama).

`SonarRestApi` решает именно эти задачи: даёт **одно окно**, в котором инженер или руководитель команды может пройти по всем замечаниям проекта, разметить их, выгрузить в нужные форматы и получить AI-подсказки — **не переключаясь в браузер** и не выполняя десятки однотипных кликов в SonarQube.

Изначально проект задумывался как веб-обёртка (REST API + Web UI + консоль), но в текущей итерации это **полноценный автономный GUI-клиент**, работающий с SonarQube Web API напрямую через `HttpClient`.

---

## Что внутри

| Компонент | Где | Что делает |
|---|---|---|
| **GUI-клиент (Swing)** | `src/main/java/ru/miacomsoft/sonar_gui/` | Точка входа `Main`, окно `MainFrame`, верхняя панель `TopBar` |
| **Вкладка «Per-File»** | `tabs/perfile/` | Постраничный просмотр issues, сгруппированных по файлам; выделение, фильтрация, массовые действия |
| **Вкладка «Выгрузка отчётов»** | `tabs/report/` | 13 типов экспорта: Jira, MD, TXT, Confluence, HTML, LLM, Team/Module, Jira-задачи и др. |
| **Sonar API (прямой)** | `backend/SonarIssuesApi`, `SonarBulkApi`, `SonarClient` | Прямые запросы к `/api/issues/search`, `/api/sources/*`, `/api/issues/bulk_change`, `/api/components/tree` |
| **Сервисный слой** | `common/services/` | Тонкие обёртки: `IssueService`, `MarkService`, `SetTagsService`, `SnippetService`, `PromptService`, `AiResolveService`, `TagsService`, `ProjectsService`, `HealthService` |
| **AI-обработка** | `backend/ollama/`, `PerFileMassAiDialog` | Диалог «Массовая ИИ обработка»: для каждого issue — промпт → Ollama → разбор ответа → `bulk_change` + теги |
| **Jira-интеграция** | `backend/jira/` | `JiraClient`, `JiraIssueService`, `JiraFieldService`, `JiraEpicService`, `JiraUserService`, `JiraTeamService`, `JiraNfeedService`, `JiraLabelService`, `JiraIssueCommentService`, `JiraIssueAttachmentService`, `JiraTempoTeamService` |
| **Экспортёры** | `backend/exporters/` | `HtmlPerFileExporter`, `HtmlTeamPerFileExporter`, `QualTeamHtmlExporter`, `QualProjectHtmlExporter`, `LlmMdExporter`, `TeamModuleMdExporter`, `MdExporter`, `TxtExporter`, `JiraExporter`, `ConfluenceExporter`, `StatsHtmlExporter` |
| **Маппинги** | `backend/TeamMapping.java`, `ProductMapping.java` | Парсинг `team_mapping.csv` (файл → отдел/модуль) и `product_mapping.csv` (проект → продукт, команда-владелец) |
| **Шаблоны промптов** | `prompts/*.txt` | Редактируются на лету — применяются со следующего вызова |
| **Bootstrap** | `backend/BootstrapFiles.java` | Создаёт `app.properties`, `session.txt`, `team_mapping.csv`, `product_mapping.csv`, `prompts/*.txt` при первом запуске |
| **Тёмная тема** | `common/DarkTitleBarUtil.java` | Нативная тёмная рамка окна на Windows 10/11 (через WinAPI + JNA) |

---

## Быстрый старт

```bash
# 1. Собрать
mvn clean package

# 2. Запустить (fat-JAR со всеми зависимостями)
java -jar target/SonarRestApi-1.0.0-full.jar

# 3. При первом запуске автоматически создаются:
#    app.properties       — настройки SonarQube, Jira, Ollama
#    session.txt          — cookie-сессия Jira
#    team_mapping.csv     — привязка файлов к отделам и модулям
#    product_mapping.csv  — привязка проектов к продуктам
#    prompts/*.txt        — шаблоны промптов для LLM
#
# 4. Откроется диалог «Настройки» — заполните подключение к SonarQube
#    (url, user, auth, token / cookie)

# 5. В верхней панели нажмите «↻» — загрузится список проектов
# 6. Выберите проект → откроется вкладка «Per-File» с issues
```

Через 1–3 минуты (в зависимости от размера проекта) данные загружены, вкладки работают.

---

## Два рабочих режима

### 1. Per-File (просмотр и разметка)

Показывает issues, сгруппированные по файлам, с пагинацией по 3000 записей.

- **Фильтры:** правило, сообщение, статус, «Скрыть обработанные».
- **Выделение:** чекбоксы на уровне строки, файла, страницы, глобально (все страницы).
- **Двойной клик** по строке → `PerFileIssueDialog` (детали, код, теги, статус, комментарий, AI-резолюция).
- **Правый клик** → контекстное меню: сгенерировать промпт, редактировать теги, массовое действие, массовая ИИ-обработка, Reopen.
- **Массовые действия:** `PerFileBulkDialog` (статус + комментарий + теги) и `PerFileMassAiDialog` (по каждому issue: промпт → Ollama → ответ → применить).

### 2. Выгрузка отчётов

Тонкая настройка фильтров (статус, критичность, качество, теги, исключённые теги, правила, текст) и запуск одного из **13 типов экспорта**:

| # | Тип | Что создаёт |
|---|---|---|
| 1 | Jira | TXT в Jira-разметке (`h4.`, `*...*`, `{code}`) |
| 2 | Markdown | MD-файлы с кодом и ссылками |
| 3 | TXT | Простой текстовый отчёт |
| 4 | Confluence | HTML, готовый для вставки в Confluence |
| 5 | HTML по файлам | ZIP или папка с HTML на каждый файл |
| 6 | HTML + команды | То же + префикс `(Отдел)[Модуль]_` из `team_mapping.csv` |
| 7 | Team HTML | Папка `<Отдел>/<Модуль>/файл.html` |
| 8 | Сводка по Quality/Severity | TXT-сводка `QUAL × SEV` |
| 9 | LLM MD | MD-промпты «исправь файл» — по одному на файл (ZIP или папка) |
| 10 | Отчёт по командам | MD с префиксом отдела/модуля |
| 11 | Отчёт по командам HTML | 4-поточная генерация HTML: `QUAL/SEV/Отдел/Модуль` |
| 12 | Сводка по проектам HTML | Мультипроектный HTML-отчёт с опциональным **созданием задач в Jira** по каждой паре (проект, QUAL, SEV) |
| 13 | Глубокий отчёт по проектам | `Продукт/Проект/QUAL/SEV/файл.html` + опционально Jira-задачи |

---

## Ключевые концепции

- **Прямое подключение к SonarQube.** GUI ходит в SonarQube Web API через `java.net.http.HttpClient`. Промежуточного сервера нет — `ServerState` держит `SessionManager` + `SonarClient` и отдаёт `newApi(project)` / `newBulk()`.
- **Единый файл настроек — `app.properties`.** В нём секции: `sonar.*`, `ollama.*`, `jira.*`, `jira.epic.*` (эпики по `QUAL:SEV`). Читается при старте, перечитывается по «Перезагрузить сессию».
- **Bootstrap при первом запуске.** `BootstrapFiles.ensureAll` создаёт все конфиги, чтобы приложение сразу работало «из коробки».
- **Обход лимита SonarQube в 10 000 issues.** `SonarIssuesApi` при `Can return only the first 10000 results` автоматически переключается: `byStatuses → byParts (sev × qual) → byFiles (рекурсивное деление пакетов при HTTP 414)`. Плюс адаптивное снижение `ps` при ошибке лимита (`getJsonWithPsFallback`).
- **Совместимость версий SonarQube.** `sanitizeStatuses` маппит legacy-статусы (`REOPENED→OPEN`, `CLOSED→FIXED`, `WONTFIX→FALSE_POSITIVE`, `RESOLVED→FIXED`) и парсит `AllowedStatuses` из текста ошибки сервера.
- **Сниппеты с подсветкой.** Цепочка `issue_snippets → sources/lines (around) → sources/lines (head)`. Маркеры `§HL_START§/§HL_END§` сохраняют подсветку при рендере в HTML/MD/TXT.
- **Теги и статусы — через `bulk_change`/`set_tags`.** `MarkService.markOne` использует стаб `Issue` (только `key`), не загружая полный issue.
- **Промпты — файлы.** `prompts/*.txt` с `[TAG]`-плейсхолдерами (`[RULE_NAME_OR_KEY]`, `[CODE]`, `[TAGS_LIST]`, `[STATUS]`…). Правки применяются со следующего вызова.
- **AI-резолюция.** Ответ Ollama парсится `OllamaResponse` — извлекаются `status`, `comment`, `tags`, `fixDecision` (`require-fix` / `not-require-fix` — взаимоисключающие).
- **Jira-интеграция.** Cookie-аутентификация из `session.txt`. Создание задач: проект + тип + summary + description + assignee (`/rest/api/2/myself`) + Epic Link (через `createmeta` → поиск поля `Epic Link`).
- **Team/Product-маппинг.** `team_mapping.csv` — колонки «Форма», «Компонент», «Владелец тМИС», «Переопределяется формами» (алиасы). `product_mapping.csv` — колонка «Sonar_ID» → продукт, команда-владелец.

---

## Структура проекта

```
SonarRestApi/
├── pom.xml
├── README.md
├── app.properties                 ← создаётся при первом запуске
├── session.txt                    ← cookie-сессия Jira (создаётся)
├── team_mapping.csv               ← создаётся
├── product_mapping.csv            ← создаётся
├── prompts/                       ← шаблоны промптов (создаются)
│   ├── auto-resolve.txt
│   ├── status-comment.txt
│   ├── bulk-status-comment.txt
│   └── analyze-issue.txt
└── src/main/java/ru/miacomsoft/sonar_gui/
    ├── Main.java                  ← точка входа
    ├── backend/
    │   ├── BootstrapFiles.java, Defaults.java, Issue.java, Measures.java
    │   ├── SonarClient.java, SonarIssuesApi.java, SonarBulkApi.java, SonarMeasuresApi.java
    │   ├── SessionManager.java, ServerState.java
    │   ├── PromptTemplate.java, PromptBuilder.java
    │   ├── TeamMapping.java, ProductMapping.java, Reporter.java
    │   ├── ollama/                ← OllamaClient, OllamaConfig, OllamaResponse
    │   ├── jira/                  ← JiraClient + 10 сервисов
    │   └── exporters/             ← 11 экспортёров (HTML/MD/TXT/Jira/Confluence/LLM/Qual/Team)
    ├── client/                    ← SonarApiClient (legacy), SseListener
    ├── common/
    │   ├── GuiContext.java, GuiStyle.java, UiHelpers.java, VersionUtil.java
    │   ├── DarkTitleBarUtil.java, MultiSelectDropdown.java, Reloadable.java
    │   ├── dialogs/IssueHistoryDialog.java
    │   └── services/              ← IssueService, MarkService, SetTagsService, SnippetService,
    │                                 TagsService, PromptService, AiResolveService,
    │                                 ProjectsService, HealthService
    ├── frame/
    │   ├── MainFrame.java, TopBar.java
    │   ├── SettingsDialog.java, SessionDialog.java, OllamaSettingsDialog.java
    └── tabs/
        ├── perfile/               ← PerFilePanel + загрузчик + карточки + диалоги
        └── report/                ← ReportFilterPanel + ReportExportService +
                                     диалоги (MultiProjectSelect, ReportExport, JiraHeader…)
```

---

## Требования

- **JDK 17+**, **Maven 3.8+**
- **SonarQube** 9.x / 10.x
- **Jira** (для создания задач и эпиков) — опционально
- **Ollama** — опционально, для AI-функционала

---

## Документация

Актуальная документация — в этом README и в исходном коде. Файлы в `doc/` описывают **предыдущую** итерацию (REST API + Web UI + консоль) и **не соответствуют** текущей версии GUI-клиента.

---

## Известные ограничения и точки роста

- **Один SonarQube на сессию.** `ServerState` держит один `SessionManager` — переключение между инстансами SonarQube требует перезапуска.
- **`SonarBulkApi.setTags`** не батчевый — отправляет по одному `set_tags` на issue (для тысяч issues медленно).
- **`OllamaClient.chat`** без retry/backoff — повторные попытки реализованы только локально в `PerFileMassAiDialog`.
- **`SonarClient`** не обновляет XSRF-токен после ответа — при ротации `XSRF-TOKEN` возможны 403.
- **`SonarIssuesApi.effectivePsLimit` / `serverAllowedStatuses`** — `static volatile`, глобально на процесс, а не на проект/хост.
- **Устаревшие классы** — `ReportPanel`, `ReportRowModel`, `HtmlPerFileFullExporter`, `HtmlTeamPerFileExporter` (дублируют актуальные экспортёры), `GuiContext.legacyApi`, `MarkService.markBulk`.

---

## Поддержка

- **Что-то не работает при старте** → проверьте `app.properties` (создан ли, заполнен ли `sonar.*`) и лог в консоли.
- **`401 Unauthorized` от SonarQube** → обновите `sonar.token` (или `sonar.cookie`) в диалоге «Настройки → SonarQube».
- **Не создаются задачи Jira** → проверьте `session.txt` (Cookie + Request URL) и `jira.*` в `app.properties`, а также наличие эпиков по `QUAL:SEV`.
- **Ollama не отвечает** → «Файл → Настройки Ollama» → «Проверить» (загрузит список моделей) → выберите модель → «Сохранить».
- **Не работает тёмная рамка окна** → это Windows-специфично; на Linux/macOS применяется только тёмная тема Swing-компонентов.
- **Ошибка `Can return only the first 10000 results`** → приложение должно обработать её автоматически (разбиение по частям); если нет — пришлите лог из консоли.