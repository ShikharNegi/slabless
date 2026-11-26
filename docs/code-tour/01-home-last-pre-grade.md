# Code tour 1: the Home screen's "Last pre-grade" card

This tour follows one small feature from the database to the screen: the card on Home that shows
your most recent pre-grade. It's written for a Java/Spring developer who hasn't used Kotlin or
Android yet. Every file it mentions is in `app/src/main/java/app/slabless/`.

What the feature does:

- Home shows the newest pre-grade: its estimated range in a ring, the front's centering, and the
  main thing holding the grade back.
- While the close-ups are still being analysed it says so ("…", "3 of 8 close-ups done"); if the
  analysis failed it says "Couldn't finish".
- Tapping the card opens that pre-grade (or its progress screen); "See all" opens the Grades tab.
- It updates by itself: finish a pre-grade and Home already shows it when you come back.

## 1. The shape of it

Data flows one way, through four layers you already know from Spring:

| Android (this app)            | Spring equivalent                        | File                                  |
|-------------------------------|------------------------------------------|---------------------------------------|
| Room entity + DAO             | JPA entity + Spring Data repository      | `data/db/dao/PreGradeDao.kt`          |
| Repository                    | `@Service`                               | `data/grading/PreGradeRepository.kt`  |
| ViewModel                     | Controller that builds the model         | `ui/home/HomeViewModel.kt`            |
| Composable functions          | The view template (Thymeleaf, JSP…)      | `ui/home/HomeScreen.kt`               |

The big difference from a web app: there's no request/response. The screen **subscribes** to the
data. When a row changes in the database, the new value travels up through every layer and the
screen redraws itself. The type that carries those changing values is `Flow`, which works much like a
reactive `Flux` (Project Reactor), if you've used WebFlux.

## 2. Kotlin in five minutes (only what this feature uses)

```kotlin
val x = 5                 // final variable (Java: final var x = 5;)
var y = 5                 // variable you can reassign
val name: String? = null  // "?" = may be null. Without "?", null isn't allowed at all
name?.length              // safe call: null if name is null (no NullPointerException)
name?.let { use(it) }     // run the block only when not null; "it" is the value
"Centering $text"         // string template (Java: "Centering " + text)
```

- **`data class`** is a Java `record`: fields, `equals`, `hashCode`, `toString` and `copy()` for free.
- **Default and named arguments** replace overloads and builders:
  `PreGradeUi(id, "–", 0f, "Couldn't finish", centering, note = "Tap to try again")` sets only the
  `note` among the optional fields; the rest keep their defaults.
- **`when`** is a `switch` that returns a value and must cover every case (the compiler checks).
- **Lambdas** are written `{ a, b -> ... }`; when the last argument of a function is a lambda it goes
  outside the brackets: `list.map { it.name }`.
- **Extension functions** add a method to a class you don't own:
  `fun PreGradeWithCard.toHomeUi(...)` lets you write `row.toHomeUi(estimate)`. Inside it, the row is
  `this`. It's compiled to a plain static method; nothing is changed in the class.

## 3. The database query: `PreGradeDao.observeLatest()`

```kotlin
@Transaction
@Query("SELECT * FROM pre_grades ORDER BY created_at DESC, id DESC LIMIT 1")
fun observeLatest(): Flow<PreGradeWithCard?>
```

- **Room** is Android's ORM on top of SQLite. Like Spring Data, you write an interface with
  `@Query`, and Room generates the implementation at build time (it even checks the SQL then).
- It returns a **`Flow`**, not a value: Room re-runs the query whenever the `pre_grades` table changes
  and sends the new result. The `?` means "null when there are no pre-grades".
- `PreGradeWithCard` is the row plus the card it's linked to (a `@Relation`, like a JPA join).
  `@Transaction` makes Room read both in one transaction.

The repository just passes it on (`fun observeLatest() = dao.observeLatest()`). It's the one place
the rest of the app gets pre-grades from, the same reason you'd put a `@Service` in front of a
Spring Data repository.

## 4. What the card shows: `PreGradeUi` and `toHomeUi` (in `ui/home/HomeUiState.kt`)

The screen doesn't read database rows directly. It gets a small `data class` with exactly what it
draws, already formatted:

```kotlin
data class PreGradeUi(
    val id: Long,              // which pre-grade to open
    val gradeRange: String,    // "8–9", "…" or "–"
    val ringFraction: Float,   // how far round the ring is filled
    val label: String,         // "Estimated range", "Analysing close-ups", …
    val centering: String?,    // "60/40 L/R · 50/50 T/B"
    val flaggedIssue: String? = null,
    val note: String? = null,
    val inProgress: Boolean = false,
    val isNew: Boolean = false,
)
```

`toHomeUi` converts a row into it. It's a plain function (no Android, no database), so the tests
can call it directly:

```kotlin
fun PreGradeWithCard.toHomeUi(estimate: GradeEstimate?): PreGradeUi {
    val p = preGrade
    val centering = p.frontCentering()?.let { "${ratioText(it.leftRightPercent)} L/R · ..." }
    return when (p.status) {
        PreGradeStatus.ANALYSING -> PreGradeUi(p.id, "…", 0f, "Analysing close-ups", centering, ...)
        PreGradeStatus.FAILED -> PreGradeUi(p.id, "–", 0f, "Couldn't finish", centering, ...)
        PreGradeStatus.READY -> if (estimate == null) { ... } else { ... }
    }
}
```

- `p.frontCentering()?.let { ... }`: the centering text, or `null` when the front's centering
  wasn't measured (then the screen simply leaves that line out).
- `when (p.status)` covers the three states a pre-grade can be in. If someone adds a fourth state
  later, this stops compiling until it's handled, which is what you want.
- The flagged issue is the first of the estimate's reasons below 10 (they're sorted worst first).

Keeping this mapping out of the screen is the Android version of "don't put logic in the template".

## 5. Putting the screen's data together: `HomeViewModel`

```kotlin
@HiltViewModel
class HomeViewModel @Inject constructor(
    collection: CollectionRepository,
    preGrades: PreGradeRepository,
) : ViewModel() {

    val state: StateFlow<HomeUiState?> = combine(
        collection.observeSummary(),
        collection.observeRecentlyAdded(limit = 3),
        collection.observeLastPriceUpdate(),
        preGrades.observeLatest(),
    ) { summary, recent, updated, latest ->
        HomeUiState(
            ...,
            lastPreGrade = latest?.let { it.toHomeUi(preGrades.estimate(it.preGrade)) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
```

- **Hilt** is the dependency injection (think Spring's container). `@Inject constructor(...)` is
  constructor injection; `@HiltViewModel` registers the class, like `@Component`.
- A **ViewModel** holds a screen's data and survives screen rotation (Android destroys and recreates
  the screen when you rotate the phone; the ViewModel stays). It's tied to the screen's lifetime,
  roughly a request- or session-scoped bean.
- **`combine`** waits for all four flows and calls the block again whenever any of them sends a new
  value. Add a card or finish a pre-grade, and a new `HomeUiState` comes out.
- `latest?.let { ... }`: no pre-grades means `lastPreGrade = null`, and Home hides the card.
- **`stateIn(..., WhileSubscribed(5_000), null)`** keeps the last value for the screen and runs the
  database queries only while Home is visible, plus 5 seconds so a rotation doesn't restart them.
  `null` is the value before the first result arrives (the screen shows nothing for that moment).

## 6. The screen: `HomeScreen.kt`

Jetpack **Compose** builds the UI from functions marked `@Composable`. A composable doesn't
return a view object; it *describes* what should be on screen for the data it was given. When the
data changes, Compose calls it again and updates only what changed ("recomposition"). There's no
XML layout and no `findViewById`.

The screen is split in two, on purpose:

```kotlin
@Composable
fun HomeScreen(..., onOpenPreGrade: (id: Long, inProgress: Boolean) -> Unit,
               viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    state?.let { HomeContent(it, ..., onOpenPreGrade) }
}
```

- `HomeScreen` is the **stateful** part: it gets the ViewModel from Hilt and subscribes to its state
  (`collectAsStateWithLifecycle` also pauses while the app is in the background).
- `HomeContent` is **stateless**: it only takes data and callbacks. That's what the tests and the
  design previews use, with no database or ViewModel at all.

The card itself:

```kotlin
@Composable
private fun LastPreGrade(grade: PreGradeUi, onSeeAll: () -> Unit, onOpen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Last pre-grade", "See all", onSeeAll)
        SlablessCard(Modifier.fillMaxWidth(), onClick = onOpen) {
            Row(...) {
                GradeRing(grade.gradeRange, grade.ringFraction, ...)
                Column(...) {
                    Text(grade.label, ...)
                    grade.centering?.let { Text("Centering $it", ...) }
                    grade.flaggedIssue?.let { /* warning icon + text */ }
                    grade.note?.let { Text(it, ...) }
                }
            }
        }
    }
}
```

- `Column` stacks children vertically, `Row` side by side (like CSS flexbox).
- A **`Modifier`** is how size, padding, clicks and accessibility are attached:
  `Modifier.fillMaxWidth()` is "width: 100%".
- `grade.centering?.let { Text(...) }` draws the line only when there's something to show.
- `Modifier.semantics { contentDescription = ... }` on the ring is what a screen reader says
  ("Estimated grade 8–9"); the tests find the card by it too.
- Colours come from `SlablessTheme.colors` (the theme tokens), never hard-coded, so every theme
  works and passes the 4.5:1 contrast check.

## 7. Where tapping goes: `ui/navigation/SlablessAppShell.kt`

```kotlin
composable<HomeRoute> {
    HomeScreen(
        ...,
        onOpenPreGrade = { id, inProgress ->
            navController.navigate(if (inProgress) PreGradeAnalysingRoute(id) else PreGradeResultRoute(id))
        },
    )
}
```

The app is one Activity; screens are **routes** in a `NavHost`, like URL paths in a web app
(`PreGradeResultRoute(id)` ≈ `/pre-grades/{id}`). The Home screen doesn't know about navigation; it
just calls the lambda it was given. That keeps it testable and reusable.

## 8. The tests

- `ui/home/HomeViewModelTest.kt`, **`the last pre-grade card shows the newest pre-grade`**: a real
  repository on an in-memory database (like H2 in a Spring test). It saves a pre-grade, waits for the
  ViewModel's state to contain it, checks the text, then inserts a newer one that's still analysing
  and checks that it takes over.
- Same file, **`what the card says for each kind of pre-grade`**: calls `toHomeUi` directly for a
  finished, an unmeasured and a failed pre-grade. No screen, no database.
- `ui/ScreensTest.kt`, **`home buttons invoke their callbacks`**: draws `HomeContent` (with
  Robolectric, which runs Android code on the JVM without an emulator) and taps each button,
  including the pre-grade card, checking the right callback fires.

Run them with `./gradlew testDebugUnitTest --tests 'app.slabless.ui.home.*'`.

## 9. Questions to be ready for in an interview

- *Why is the mapping a separate function instead of being in the composable?* So it can be tested
  without a UI, and the screen stays a dumb drawing of data.
- *Why `Flow` instead of reading the database once?* Home stays correct without anyone telling it to
  refresh: finish a pre-grade in the background and Home is already up to date.
- *Why split `HomeScreen` and `HomeContent`?* State in one place, drawing in another: tests and
  previews use the stateless half with fake data.
- *Why `WhileSubscribed(5_000)`?* No database work while the screen isn't visible, but a rotation
  (which recreates the screen within a second) doesn't restart the queries.
- *What happens on rotation?* The composables are recreated, the ViewModel isn't, so the state is
  still there.

## 10. Try it yourself

Small changes to get a feel for it (run the tests after each):

1. In `toHomeUi`, change the failed text from "Tap to try again" to your own wording. Which test
   fails, and why?
2. When a pre-grade is linked to a card (`row.card != null`), show the card's name above the
   centering line. Hint: add a `cardName: String?` to `PreGradeUi`, fill it with `card?.name`, and
   draw it with `?.let { Text(...) }` like the centering.
3. Make the "NEW" badge also appear on a pre-grade that failed and hasn't been seen.
