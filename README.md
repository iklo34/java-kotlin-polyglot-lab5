# Лабораторна робота №5 — Інтероп Java 25 ↔ Kotlin

**Студент:** Бабело Андрій
**Тема:** Двосторонній бінарний та синтаксичний інтероп між мовами Java 25 LTS та Kotlin.

## Розрахунок варіанта

Залікової книжки немає, тому використано порядковий номер у списку групи: **N = 1**.

```
V = N mod 3 = 1 mod 3 = 1
```

**Варіант 1 — Аналітика розподілених логів та телеметрії вузлів.**

## Опис проєкту

Двошаровий мультимовний модуль: низькорівневий Java-репозиторій логів і високорівневий
Kotlin-сервіс, що паралельно аналізує чанки логів на корутинах поверх віртуальних потоків.
Java-клієнт `HybridApp` використовує Kotlin-шар так само природно, як звичайний Java-код.

```
src/main/java/ua/kpi/comsys/polyglot/java/      ← Java-шар (@NullMarked)
├── package-info.java                           @NullMarked для всього пакету
├── LogChunkRequest.java                        record + валідація в компактному конструкторі
├── LogAnalysisReport.java                      record-результат
└── JavaServerLogRepository.java                fetchLogChunk(...) : @Nullable String, I/O 150–250 мс
src/main/kotlin/ua/kpi/comsys/polyglot/kotlin/  ← Kotlin-шар
├── ServerLogExtensions.kt                      clusterBadge() + hasErrors (@get:JvmName)
└── ServerTelemetryProcessor.kt                 корутини на LoomDispatcher + Java-фасад
src/main/java/ua/kpi/comsys/java/HybridApp.java ← Java 25 клієнт (mainClass)
```

### Null-safety: JSpecify

- Пакет `ua.kpi.comsys.polyglot.java` позначено `@NullMarked`: усі типи за замовчуванням не допускають `null`.
- `fetchLogChunk` повертає `@Nullable String`: для невідомого сервера або чанка повертається `null`.
- Kotlin (з прапорцем `-Xjspecify-annotations=strict`) бачить `String?` замість платформного `String!`,
  тому сервіс **зобов'язаний** обробити `null`:

  ```kotlin
  val chunk: String = runInterruptible { repository.fetchLogChunk(request.serverId(), index) } ?: ""
  ```

  Якщо прибрати `?: ""`, збірка падає на етапі компіляції Kotlin:
  `argument type mismatch: actual type is '@Nullable() kotlin.String?', but 'kotlin.String' was expected`.
- У зворотний бік: Kotlin-параметр `serverId: String` перевіряється на вході, тож `null` з Java
  одразу дає `NullPointerException`.

### Паралельні корутини на віртуальних потоках

```kotlin
private val LoomDispatcher = Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()
```

`analyzeServerLogs` у `coroutineScope` запускає окремий `async(LoomDispatcher)` на кожен чанк
діапазону й збирає результати через `awaitAll()`. Блокуюче читання загорнуте в `runInterruptible`,
тому скасування корутини перериває `Thread.sleep` у репозиторії. Шість чанків по 150–250 мс
читаються за ~250 мс замість ~1.2 с послідовно. Сервіс реалізує `AutoCloseable`: `close()`
скасовує незавершені задачі й закриває диспатчер.

### Java-friendly ABI

| Kotlin | Як це бачить Java |
|---|---|
| `@JvmOverloads fun analyzeLogsAsync(serverId, startChunk = 0, endChunk = 5)` | три перевантаження: `(serverId)`, `(serverId, start)`, `(serverId, start, end)` |
| `@Throws(IOException::class)` на фасаді | `throws IOException`: checked-виняток для незареєстрованого сервера |
| `companion object { @JvmStatic @JvmOverloads fun create(repo = ...) }` | `ServerTelemetryProcessor.create(repo)` і `.create()`, без `.Companion` |
| `companion object { const val DEFAULT_END_CHUNK = 5 }` | `ServerTelemetryProcessor.DEFAULT_END_CHUNK` |
| `fun JavaServerLogRepository.clusterBadge()` у `ServerLogExtensions.kt` | `ServerLogExtensionsKt.clusterBadge(repo)` |
| `@get:JvmName("hasErrors") val LogAnalysisReport.hasErrors` | `ServerLogExtensionsKt.hasErrors(report)` замість `getHasErrors` |
| `CompletableFuture<LogAnalysisReport>` (через `future { }` з kotlinx-coroutines) | звичайний `CompletableFuture` |

### Дані репозиторію

| Сервер | Чанки | ERROR у чанку `i` | WARN у чанку `i` |
|---|---|---|---|
| `node-01` | 0–5 | `i` | 2 |
| `node-02` | 0–2 | 1 | `i` |
| `node-03` | 0–9 | 0 | 1 |

Вивід `HybridApp`:
```
=== Java 25 - Kotlin Polyglot Interop Application ===
Extension Result: === CLUSTER: EU-WEST-COMSYS ===
Processed result: LogAnalysisReport[serverId=node-01, totalErrors=15, totalWarnings=12, durationMs=259]
Has errors (@JvmName): true
node-02, chunks 0..5: LogAnalysisReport[serverId=node-02, totalErrors=3, totalWarnings=3, durationMs=248]
node-03, chunks 2..9: LogAnalysisReport[serverId=node-03, totalErrors=0, totalWarnings=8, durationMs=242]
Expected IOException: Server 'node-99' is not registered in cluster EU-WEST-COMSYS
Expected IllegalArgumentException: Invalid chunk boundaries
Static factory, default range: LogAnalysisReport[serverId=node-03, totalErrors=0, totalWarnings=6, durationMs=234]
Default end chunk constant: 5
```

## Збірка Gradle

- Плагіни: `java`, `application`, `kotlin("jvm")` (через `alias(libs.plugins.kotlin.jvm)`).
- `kotlin { jvmToolchain(25) }` задає JDK 25 для Java і Kotlin, тож обидва компілятори генерують байткод Java 25.
  Kotlin **2.3.0** — перша версія, що підтримує ціль JVM 25.
- Залежності з `gradle/libs.versions.toml`: `org.jspecify:jspecify`, `kotlinx-coroutines-core`,
  `kotlinx-coroutines-jdk8`, JUnit 5.
- `application.mainClass = "ua.kpi.comsys.java.HybridApp"`.
- Задача `verifyBytecodeVersion` (входить у `check`/`build`) читає заголовок кожного `.class` з
  `main` і падає, якщо major version ≠ 69.

## Запуск

Потрібна JDK 17+ для запуску Gradle. JDK 25 Gradle завантажить автоматично, якщо її немає.

Linux / macOS:
```bash
./gradlew test                 # тести
./gradlew build                # збірка + тести + verifyBytecodeVersion
./gradlew run                  # HybridApp
javap -v build/classes/kotlin/main/ua/kpi/comsys/polyglot/kotlin/*.class | grep "major version"
```

Windows (PowerShell):
```powershell
.\gradlew.bat test
.\gradlew.bat build
.\gradlew.bat run
Get-ChildItem build\classes\kotlin\main\ua\kpi\comsys\polyglot\kotlin\*.class |
    ForEach-Object { javap -v $_.FullName | Select-String "major version" }
```

Очікувано: `major version: 69`. Для `javap` потрібна JDK 25 у `PATH`; без неї те саме перевіряє
`verifyBytecodeVersion` (`OK: ... classes, major version 69 (Java 25)`).

## Тести

- `ServerTelemetryProcessorTest` (Kotlin):
  - підрахунок ERROR/WARN;
  - відсутні чанки (`null`) рахуються як порожні;
  - невідомий сервер дає порожній звіт;
  - паралельність: 10 чанків менш ніж за 1 с;
  - **кожен виклик репозиторію виконується на віртуальному потоці**;
  - рівні логів рахуються як цілі слова без урахування регістру;
  - асинхронний фасад: значення за замовчуванням, `IOException`, валідація record;
  - `close()` скасовує незавершену роботу;
  - extension-функції.
- `JavaInteropTest` (Java): усе, що має компілюватися й працювати з боку Java:
  - `ServerLogExtensionsKt.clusterBadge` і `hasErrors`;
  - перевантаження `@JvmOverloads`;
  - `create()` без `.Companion`;
  - checked `IOException` у сигнатурі;
  - валідація records;
  - `null` з репозиторію і `NullPointerException` при `null`-аргументі в Kotlin.
#   j a v a - k o t l i n - p o l y g l o t - l a b 5  
 