# Testing with commands

Every feature of Weasis is a command, so a test of the running application is a script of commands with expectations, and a test of a namespace is a unit test of its Picocli model.
The client and its syntax are described in the Agent Skill ([skills/weasis/SKILL.md](../skills/weasis/SKILL.md)); this page says how the tests are organized.

## Scripts with expectations

A `.weasis` script is one command per line.
`$name = <command>` keeps the JSON answer, `${name.path}` reads inside it, and `@expect <value> <op> <value>` asserts (`==`, `!=`, `<`, `<=`, `>`, `>=`, `~ <n> +-<tol>`, `matches <regex>`):

```text
dicom:unload --all
$load = dicom:load --path ${data} --wait
$info = dicom:info --series ${ct}
@expect ${info.modality} == CT
@expect ${info.imageCount} == 24
```

The script runs against a running instance through `script:run --file <script> --set key=value --report <junit.xml>`; `--keep-going` runs every step and reports all failures, `script:check --file` parses a script without running it, reports the quotes, verbs, options and references that would fail and lists the parameters it expects (a value written as a `${…}` reference is only known at run time, so its type is not judged; a `@fails` step may be wrong on purpose, so only its verb is checked).
`--step-timeout <s>` fails a command that takes longer and goes on as for any failing step, and `--timeout <s>` ends the run even while a command is running, so one step that hangs does not hold a suite.
A refusal is pinned like an answer: `$bad = @fails <command>` passes when the command is refused and keeps its error (`${bad.code}`, `${bad.message}`), so a bug that was a missing check becomes a one-line test.
A step asserts on a file another step wrote through `script:file --path <file or folder>`, which answers `exists`, `size` and `sha256`, or for a folder the number of files under it: an exported PDF, a CSV of measurements or a folder of DICOM files is checked like a value.
The report is a JUnit XML file, one test case per step, so a CI reads it like any other suite.
A script runs inside a checkpoint: `--rollback` restores the display when a step fails, `--keep` leaves it, and the summary names the checkpoint it created.

## Scripts shown to a person

The same script can be shown to somebody: `script:run --guided --file <script>` (or *File > Scripts*) plays it with a guide bar in the main window, and holds it wherever the script shows a caption.
`guide:show --text "…"` writes a caption in the bar; with `--pane`, `--view`, `--tool`, `--toolbar` or `--action` the caption is a callout next to that thing, which is outlined (`--dim` darkens the rest, `--pulse` animates the outline).
It points anywhere in the interface: `--at <x,y>` is a place of the image of a pane, ringed and followed under a zoom or a scroll, and `--action <menu id> --open` opens the menu down to its entry, which is highlighted.
`--pointer` draws a pointer that travels to the thing from the one pointed at before, and `--at … --to …` draws the drag from one place of the image to another; the drawn pointer presses and moves nothing.
At the manual pace the run goes on when the person presses *Next* (Alt+Enter; *Stop* is Alt+Shift+Enter, both in the shortcut preferences); with `--pace auto` it goes on after the reading time of the text, or `--seconds`.
`@section "<title>"` cuts the script in sections: the bar counts them, *Restart* plays the current one again from the display it started with, and `--from-section`/`--to-section` run a part of the script.
`@end` closes the last section: the lines below it put things back (a rollback) and are played whatever sections the run is limited to, like the lines above the first section.
When the person has to draw, wait for `graphic:completed` (the mouse is released on the finished graphic), not for `graphic:added`, which comes at the first press, before the graphic has its measurements.
A `@wait` is the turn of the person: the bar offers *Skip*, and a `@hint "<text>"` under a `@wait` or an `@expect` is what the bar says when it fails, with *Try again*.
A reference ending with `:n` gives a number with n decimals, for a text people read: `${g.graphics[0].measurements[key=length].value:1}`.
A reference that starts with `ui:` gives a label of the interface in the language shown, by the key of its message: `${ui:common.file > WeasisWin.open_files}` is *File > Open files* in English.
A caption that names a menu, a button or a panel uses it instead of the words, so it always says what the person sees; the ellipsis of the label is left out, and `script:check` reports a key that no loaded module has.
A guided run answers its caller at once and continues in the viewer: its end is the event `script:run.finished`, its steps are in the `--report` file, and `guide:info` and `guide:answer next|restart|stop|close` read the bar and press its buttons from another device.
A script answers the same whatever starts it: an answer kept under a name is asked as JSON also when the script comes from the menu or the launch arguments.
The ids of the actions are made from the English text of their labels, so `--action` and `ui:action --id` name the same thing in every language of the interface.
A script with no section, hint or caption is not a lesson: chosen in *File > Scripts*, dropped on the window or opened with *File > Open*, it is run at once after a confirmation that names the file and counts its commands, and a dialog says how it ended.
*File > Scripts* lists the lessons a site ships in the `guides` folder of its `config` folder, those of the user in the `guides` folder of their settings folder (a file of the user replaces the one of the site that has its name), the scripts played lately from a file, and *Choose a file…*; the first comment line of a script is its tooltip.

A **lesson** is a guided script started by its name.
Weasis ships its own in the jar of the core (`weasis-core/src/main/resources/guides`, listed in `index.txt`), so the signed list of digests of the distribution covers them like the code; *Help > Show me* lists them with those of the site.
`guide:lessons` lists every lesson, `guide:run --lesson <name>` starts one: a lesson of the site replaces the packaged one of its name, one of the user replaces both.
`guide:run` is the one `guide` verb a `weasis://` link may call, and from a link it starts only a packaged or a site lesson, never a file of the user or a path; the person is asked first on a card that says where the lesson comes from.
A packaged lesson is written in English and translated like the interface.
Every text it shows (its title, the titles of its sections, its captions, its hints) is an entry of `guides/messages.properties`, beside the scripts, generated from them: after a change of a lesson, `mvn test -pl weasis-core -Dtest=LessonTextsTest -Dweasis.lessons.update=true` writes the file again, and the build fails while it is out of date.
The key of an entry comes from the name of the lesson and from the English text, so a caption that is reworded gets a new key and its old translation is never shown; a reference of the script (`${g.value:1}`) is `{0}`, `{1}`… in the entry.
A name of the interface (`${ui:…}`) is such a reference too: the translator writes the sentence around it, and a text made of names only (the path of a menu offered as an answer) is not an entry.
The build fails when a lesson names a key that no module has.
The file is one Transifex resource (`weasis-lessons`), packaged with the translations of the core; when a lesson is started its texts are replaced by those of the language of the interface, and a text with no translation stays in English.
The opening comments of a lesson may also hold `# @topic <name>`, the sub-menu of *Help > Show me* it is listed under (`getting-started`, `display`, `measure`, `compare`, `export`, or a name of the site, shown as written), and `# @tool <tool-id>`, the tool panel it is about; `guide:lessons` returns both.
A lesson becomes a quiz with three things.
`$a = guide:ask --text "<question>" --choice "<A>" --choice "<B>"` shows a question in the guide bar with one button per choice (two to six) and returns `{"answer": <index from 1>, "text": <the choice>}`, which `@expect ${a.answer} == 2` checks; an expected word is written without quotes (`== import`).
`@show`, after the checks and the hint of a section, opens its demonstration: the lines down to the next `@section` or `@end` are skipped by a run that passes, and played when the person presses *Show me* on a failed check (`@show 2` offers it from the second failure only); the section is then played again, so the person does it themselves.
When the run ends the bar gives the score of the checked sections (first try, after help, shown, not done), and `script:run.finished` carries the four counts; a caller answers a question with `guide:answer <index>` and asks for the demonstration with `guide:answer show`.
A caption points at a button of the icon bar of a side with `--action stripe/<id>` (`stripe/import`, `stripe/retrieve`…, listed by `ui:actions --filter stripe/`).
A lesson that works on the image shown says so with the line `# @needs image` in its opening comments: started with no image open, it does not run; a dialog says an image is needed and offers the lesson `open-images`, which shows where images are opened from and waits until one is shown.
A packaged lesson takes no parameter, plays on what is open, and puts the display back in its closing lines (`@end`, then `state:rollback`); the build checks this, runs `script:check` on each lesson against a live instance, and plays the tour of the window to its end.
What a guided run drew in the images with `view2d:annotate` is removed when the person closes the bar, unless the run was started with `--keep`; `view2d:clear-ai --id` removes chosen graphics.
In a run that is not guided the captions draw nothing and nothing holds, so a lesson is also a check: `skills/weasis/scenarios/guided-lesson.weasis` is an example.
A site closes the captions to remote callers with `weasis.commands.remote.namespaces=*,-guide`; a `weasis://` link never reaches them.

A quiz can set a task on an image.
A value is checked with a tolerance: `@expect ${m.measurements[key=length].value} ~ 50 +- 1`.
A place is checked with `view2d:match`, which compares the last graphic the person drew with a reference in image pixels (`--point x,y`, `--rect x,y,w,h` or `--polygon …`) and returns numbers for `@expect`: `distance` and `nearest` (from the center and from the closest vertex of the graphic, in the unit of the viewer), `inside`, `touches` (a vertex is in the region), `overlap` (two areas, from 0 to 1), the `measurements` of the graphic, and `target.image` for "on the right image".
The graphics that commands draw, on the layer `AI`, are not taken for the answer of the person: a demonstration draws the reference with `view2d:measure`.
A lesson names the public images it works on with `# @data <https address of a manifest or of a ZIP of DICOM files>` in its opening comments: the person is asked before the download, the images are loaded, and the lesson opens the series it wants with `dicom:open --series`.
When the person goes on after a failed check, the rest of the section is skipped: the lines that follow a check may say that the answer was right.
The same quiz is played as an assessment with `guide:run --lesson <name> --assess` (or `script:run --guided --assess`): the person is told so on a card before the run, the bar offers no *Restart*, and in a section a failed check or a turn that ran out of time gets no hint, no second try and no demonstration; it counts as not done and the next section comes.
When a quiz ends, the bar offers *Save the result…*, which writes how it went to a file the person chooses; `guide:result` returns the same JSON document for the last quiz that ended: the script, the mode, the times, the score, and each checked section with its outcome (`first-try`, `helped`, `shown`, `not-done`), its failed checks and the answers given to its questions.
The document says nothing of who played the quiz and nothing of the images.

## The smoke suite

[tests/smoke](../tests/smoke/README.md) is the suite of a candidate build: `SmokeSuiteTest` starts one Weasis from the local Maven repository on a synthetic study with known geometry and values, runs every script of the folder through the command client and turns each into a JUnit report.
It runs under `xvfb-run` in CI after the install, and on a workstation with:

```bash
mvn -B -ntp install -DskipTests
xvfb-run -a mvn -pl tests -Dweasis.smoke=true -Dtest=SmokeSuiteTest -Dsurefire.failIfNoSpecifiedTests=false test
```

A scenario leaves the display as it found it, so the scripts stay independent.

## The tests a namespace carries

Next to its `CommandExtension`, a namespace pins its contract with plain JUnit tests on the model, without a running application:

- a **vocabulary test**: `CommandVocabulary.violations(namespace, model)` and `CommandVocabulary.resultViolations(namespace, model)` are empty, so every value is labelled and typed and every verb declares its result;
- a **parse test** of the command lines it documents: `CommandModel.parse(model, "sample:info --json")` does not throw, so a documented line keeps parsing across releases (`LegacyCommandsTest` of the package namespaces pins the 4.x lines Weasis keeps);
- an **execution test** where the verb has no UI dependency: `CommandModel.execute(model, "info", args)` returns a `CommandResult` with the status and the body to check.

The plugin archetypes generate the first two for the sample namespace.

## How a bug becomes a script

A bug reported by a tester or found by an agent is reproduced as a script: the commands that load the data, the verb that misbehaves, and the `@expect` that states the right answer.
The script joins the suite with the issue number in a comment, fails until the fix lands and guards the behavior afterwards.
When the data cannot be synthetic, the scenario names the public dataset it needs and the suite skips it where the dataset is absent.
