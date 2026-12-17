# Writing scripts, lessons and quizzes

Everything Weasis does is a command, and a `.weasis` script is a list of commands.
The same file is a batch of commands, a test, a tour of the interface shown to a person, a lesson of *Help > Show me*, or a quiz that scores a student.
This page explains the concepts and the whole language, for:

- contributors who add a lesson to Weasis or to the *Help* menu;
- plugin authors who make their namespace usable in scripts and want to show their tool;
- authors of an assistant, an agent that talks to the person through captions while it drives the viewer;
- teachers who write lessons and quizzes for students;
- anyone who asks a language model to write a script: give it this page, then the reference of the commands.

The commands themselves (their options and the JSON they answer) are described by the running instance: `weasis-cli help`, `help <namespace>:<verb>`, and `help --markdown` for the whole reference ([skills/weasis/reference.md](../skills/weasis/reference.md) is a copy).
How scripts are organized as tests is in [testing-with-commands.md](testing-with-commands.md).

## Concepts

One word per concept, the same in the commands, the JSON answers and this page.

- **Command**: `namespace:verb --option value`, the one way to act on Weasis; it answers JSON.
- **Script**: a text file (`.weasis`, UTF-8) with one command per line, run in one call by `script:run`.
- **Step**: one line of a script that does something: a command, an expectation, a wait.
- **Parameter**: a value given to a run with `--set name=value` and read as `${name}`.
- **Reference**: `${…}`, a value read at run time from a parameter, the answer of an earlier step, an event, or a label of the interface.
- **Handle**: an id a command answers and another command takes (a view id, a series UID, a graphic id); a script keeps it in a reference and never writes it down.
- **Expectation**: `@expect`, a step that compares two values; it is what turns a script into a test.
- **Refusal**: a command that must fail, written `@fails`; the step passes when it is refused.
- **Event**: a change of state the instance publishes (`graphic:completed`, `view2d:windowLevel.changed`); `@wait` holds the script until one comes.
- **Checkpoint**: a saved display state (`state:checkpoint`) that `state:rollback` brings back.
- **Guided run**: a run shown to the person at the screen with a guide bar (`script:run --guided`); the person paces it.
- **Caption**: a text shown to the person, in the guide bar or as a callout next to what it points at (`guide:show`); in a guided run it holds the script until the person goes on.
- **Turn**: a `@wait` in a guided run: the person acts in the viewer, the script waits for the event.
- **Section**: a part of a script opened by `@section "<title>"`; the bar counts sections and *Restart* plays the current one again.
- **Check**: an `@expect` or a `@wait` inside a section; a section with a check is scored.
- **Hint**: `@hint "<text>"` under a check, what the bar says when the check fails.
- **Demonstration**: the lines after `@show`, played only when the person asks to be shown after a failed check.
- **Closing lines**: the lines after `@end`, which put things back; they always run.
- **Lesson**: a guided script started by its name, from the menu, a command or a `weasis://` link.
- **Quiz**: a lesson whose sections are checked, with questions (`guide:ask`) or tasks on an image; it ends with a score.
- **Assessment**: a quiz played with `--assess`: no hint, no second try, no demonstration.
- **Result**: the JSON document of how the last quiz went (`guide:result`), with nothing about the person or the images.

## What to build

| Goal | What it is | How it starts |
|---|---|---|
| Automate a task | a script with no caption | `script:run --file`, `weasis-cli --script`, *File > Scripts*, a file dropped on the window |
| Test a behavior | a script with `@expect` and `@fails` | `script:run --file … --report junit.xml`, the smoke suite |
| Show the interface | a guided script with captions | `script:run --guided --file`, *File > Scripts* |
| Teach a task | a lesson with turns and hints | *Help > Show me*, `guide:run --lesson <name>`, a link |
| Assess a student | a quiz | `guide:run --lesson <name> --assess` |
| Assist a person live | no script: an agent sends `guide:show` and reads events | `weasis-cli` from the agent |

A script with no section, hint or caption is not a lesson: started from the menu or dropped on the window, it runs after a confirmation that names the file and counts its commands, and a dialog says how it ended.

## The language

A script is a list, not a program: no loop, no condition, no function.
Each line is read on its own, in order; `#` starts a comment line, blank lines are ignored, and a line that ends with `\` continues on the next one.

| Line | Meaning |
|---|---|
| `<command>` | Runs a command, as `weasis-cli` would send it. |
| `$name = <command>` | Runs it and keeps its JSON answer under `name`. |
| `@expect <value> <op> <value>` | Compares two values; the step fails when the comparison is false. |
| `$name = @fails <command>` | The command must be refused; its error is kept (`${name.code}`, `${name.message}`). |
| `[$name =] @wait <event-glob> [--timeout s] [--where key=value]` | Holds until a matching event comes (30 s by default, 3600 s at most); its payload is `${event.…}`, and `${name.…}` when named. |
| `@section "<title>"` | Opens a section, up to the next `@section` or `@end`. |
| `@hint "<text>"` | The text the guide bar shows when the `@expect` or `@wait` just above fails. |
| `@show [n]` | Opens the demonstration of the section, offered after the first failed check, or the n-th. |
| `@end` | Closes the last section; the closing lines follow. |

The lines before the first section and after `@end` belong to no section: they run in every run, whatever part of the script `--from-section` and `--to-section` choose.

### References

| Form | Gives |
|---|---|
| `${name}` | a parameter, or the whole answer kept under that name |
| `${name.a.b}` | a field inside the answer |
| `${name.list[2]}` | an element of an array, counted from 0 |
| `${name.list[key=length]}` | the element of an array whose field `key` is `length` |
| `${name.path:1}` | a number rounded to 1 decimal (0 to 6), for a text a person reads |
| `${event.field}` | the payload of the last event a `@wait` received |
| `${ui:key}` | a label of the interface, in the language shown, by its message key |
| `${ui:key1 > key2}` | a path of labels joined as the menu shows it: `${ui:common.file > WeasisWin.open_files}` |

Indexes inside a reference count from 0, as in JSON; every index a command takes (panes, images, sections, choices) counts from 1.
A measurement is read by its stable key, never by its position: `${m.measurements[key=length].value}`.

### Expectations

The operators are `==`, `!=`, `<`, `<=`, `>`, `>=`, `matches <regex>` and `~ <n> +- <tolerance>`.
A number is compared as a number, anything else as text; an expected word is written without quotes (`@expect ${a.text} == import`).
A measured value is checked with a tolerance: `@expect ${g.measurements[key=length].value} ~ 50 +- 1`.

### Opening comments

The comment lines at the top of a script, before its first step, describe it.

| Line | Meaning |
|---|---|
| first comment line | The title: the entry of the menu, the tooltip, what `guide:lessons` answers. In a lesson, the part before a colon is the menu entry. |
| `# @topic <name>` | The sub-menu of *Help > Show me*: `getting-started`, `display`, `measure`, `compare`, `export`, or a name of the site, shown as written. |
| `# @tool <tool-id>` | The tool panel the lesson is about. |
| `# @needs image` | The lesson works on the image shown: with none, it does not start, and the person is offered the lesson `open-images`. |
| `# @data <https URL>` | Public images to work on: a manifest (`.xml`) or a ZIP of DICOM files; the person is asked before the download, and the script opens the series it wants with `dicom:open --series`. |
| `# @setup <id>` | A setup without data to start from: an installed one, or `<id>.weasis-setup.json` beside the lesson; the script opens it after its checkpoint. |

## How a guided run plays

A guided run answers its caller at once and goes on in the viewer.

- A caption (`guide:show`) holds the script until the person presses *Next* (Alt+Enter); at the automatic pace (`--pace auto`) it holds for the reading time of the text, or `--seconds`.
- A `@wait` is a turn: the bar offers *Skip* while the person acts.
- A check that fails shows its hint with *Try again*; a section with `@show` also offers *Show me*, which plays the demonstration, then the section again so that the person does it themselves.
- When the person goes on after a failed check, the rest of the section is skipped, so the lines that follow a check may say that the answer was right.
- A command that fails asks the person whether to try the section again.
- *Restart* plays the current section again from the display it started with; *Stop* (Alt+Shift+Enter) ends the run, and the closing lines run.
- What the run drew in the images with `view2d:annotate` is removed when the bar is closed, unless the run was started with `--keep`.
- When the run ends, the event `script:run.finished` carries its status and the score; `script:section.started` comes at each section.

In a run that is not guided, captions draw nothing and hold nothing, a `@wait` waits for the event, hints and demonstrations are skipped: a lesson is also a check of itself.

## Pointing at things

A caption points at something with one option, and that thing is outlined; `--dim` darkens the rest, `--pulse` animates the outline, `--pointer` draws a pointer that travels from what the caption before pointed at.
Ids are handles: read them from the instance, never guess them.

| Option of `guide:show` | Points at | Ids from |
|---|---|---|
| `--pane <n>` | a pane of the selected view | the grid of `workspace:list` |
| `--view <id>` | a view | `workspace:list` |
| `--tool <id>` | a tool panel | `workspace:panel` |
| `--toolbar <id>` | a toolbar | the state the `ui:` verbs answer |
| `--action <id>` | a button, or a menu entry with `--open` | `ui:actions` (`--filter stripe/` for the buttons of the side bars) |
| `--at x,y` | a place of the image, followed under a zoom or a scroll | image pixels, as `view2d:graphics` answers them |
| `--at x,y --to x,y` | a drag from one place to the other | image pixels |

An action id is made from the English text of its label (`menu/file/open-files`, `toolbar/lut/invert-colors`, `menu/help/show-me/<topic>/<lesson>`), so it is the same in every language.
What is not on screen cannot be pointed at: show it first (`workspace:panel --side TOOLS --slot TOP --tool measure`, `workspace:explorer …`).
Events are listed with their payloads by `events:list`, measurement tools by `measure:tools`, window presets by `view2d:preset`.

## Writing for a person

- One idea per caption, in plain words; a caption is at most 500 characters and a choice 60.
- Name what the person sees with `${ui:…}`, never with words of your own, so the caption matches the interface in any language; `script:check` reports a key that no loaded module has.
- Round the numbers you show: `${m.value:1}`.
- Wait for `graphic:completed` (the mouse is released on the finished graphic), not `graphic:added`, which comes at the first press, before the graphic has its measurements.
- What a command draws goes on the `AI` layer and is never taken for the answer of the person; a demonstration draws its reference with `view2d:measure`.
- Use the words of the glossary (`help glossary`) and American English: the build rejects the words to avoid in the lessons of Weasis.
- Take a checkpoint first and roll back in the closing lines, so the person gets their display back:

```text
$cp = state:checkpoint --label "before the lesson on …"
…
@end
$back = state:rollback --to ${cp.checkpoint}
```

## Lessons

A lesson is named by its file name without `.weasis`: lowercase letters, digits and dashes.
Three places hold lessons, and a lesson replaces another of the same name in this order:

| Source | Where | Trusted as |
|---|---|---|
| packaged | `weasis-core/src/main/resources/guides`, listed in `index.txt` | the viewer: the signed digests of the distribution cover it |
| site | `config/guides` of the resources package of the site | the administrator |
| user | `guides` of the settings folder | the person only |

*Help > Show me* lists the packaged and site lessons by topic; *File > Scripts* lists the site and user lessons with the scripts played lately.
`guide:lessons` lists every lesson, `guide:run --lesson <name>` starts one.
`guide:run` is the one `guide` verb a `weasis://` link may call; from a link it starts only a packaged or site lesson, after a card that says where the lesson comes from.

A packaged lesson takes no parameter, plays on what is open (or on its `@data`), and ends with `@end` and a rollback.
It is written in English; each text it shows (title, section titles, captions, hints, choices, the label of its checkpoint) is an entry of `guides/messages.properties`, generated from the scripts and translated on Transifex as the resource `weasis-lessons`.
The key of an entry comes from the lesson name and the English text, so a reworded caption gets a new key and an old translation is never shown for it; a reference in the text is `{0}`, `{1}`… in the entry, and a text made of `${ui:…}` only is not an entry.
After a change of a packaged lesson:

```bash
mvn test -pl weasis-core -Dtest=LessonTextsTest -Dweasis.lessons.update=true
```

The build fails when the messages are out of date, when a lesson has a parameter, does not put the display back or names an unknown label, and when a lesson uses a word to avoid; the smoke suite runs `script:check` on every lesson against a live instance and plays `run-a-script` to its end.
Only packaged lessons are translated: write a site or user lesson in the language of its readers; its `${ui:…}` labels still follow the language of the interface.

## Quizzes

A lesson becomes a quiz with checks in its sections, hints, and demonstrations.

- **A question**: `$a = guide:ask --text "<question>" --choice "<A>" --choice "<B>"` shows two to six buttons and answers `{"answer": <index from 1>, "text": <the choice>}`, checked with `@expect ${a.answer} == 2`.
- **A task in the interface**: read the state after the turn and check it, as `@expect ${p.explorer.slots[1]} == import` after `$p = workspace:panel`.
- **A measurement**: wait for `graphic:completed`, then check the value with a tolerance.
- **A place in the image**: `view2d:match` compares the last graphic the person drew with a reference in image pixels (`--point`, `--rect` or `--polygon`) and answers `distance`, `nearest`, `inside`, `touches`, `overlap`, the `measurements` of the graphic and `target.image`.

Each checked section ends with one of four outcomes: `first-try`, `helped` (passed after a failed check), `shown` (the demonstration was played) or `not-done`.
In an assessment, a failed check or a turn that ran out of time counts as `not-done` and the next section comes; there is no *Restart*.
When a quiz ends, the bar offers *Save the result…*, and `guide:result` answers the same document: the script, the mode, the times, the score and each section with its outcome, failed checks and answers.
It says nothing of who played the quiz and nothing of the images.

## Assistants

An agent can guide a person without writing a script.
Outside a guided run, `guide:show` shows a caption until it is replaced, closed, or `--seconds` pass, and `guide:clear` removes it; `view2d:annotate` points inside the image, `view2d:clear-ai` removes what the agent drew.
The agent watches what the person does through the event stream (`weasis-cli events --filter … --count 1 --timeout 60`) instead of polling.
It can also start a lesson (`guide:run`) and pace it from another device: `guide:info` reads the bar (`state`, section, text, `choices`), and `guide:answer next|restart|show|stop|close|<n>` presses its buttons.
A site closes the captions to remote callers with `weasis.commands.remote.namespaces=*,-guide`.
The rules an agent follows with `weasis-cli` (handles, masking, refusals) are in the Agent Skill, [skills/weasis/SKILL.md](../skills/weasis/SKILL.md).

## Plugins

A plugin is usable in scripts through what it registers: the verbs and events of its command namespace, the actions of its menus and toolbars (with ids made from their English labels), its tool panels, its measurement tools, and the keys of its messages for `${ui:…}`.
A plugin that adds only Swing components is invisible to scripts; see [plugins.md](plugins.md) for a command namespace and the checks of its vocabulary.
Packaged lessons are those of the core jar: a lesson about a plugin ships in the `config/guides` folder of the site, or in the user's `guides` folder.
Check it against an instance that loaded the plugin with `script:check`, as the smoke suite does for the packaged lessons.

## Writing a script with a language model

Give the model this page and the reference of the instance (`weasis-cli help --markdown`, or `help --json` for the descriptor), then hold it to these rules:

1. Use only verbs and options of the reference, and only the line forms of [The language](#the-language): no loop, no condition, no shell.
2. Never write a handle: keep the answer of the step that produces it and read it with a reference.
3. Read ids of actions, panels, events, presets and tools from the instance (`ui:actions`, `workspace:panel`, `events:list`, `view2d:preset`, `measure:tools`) before using them.
4. Name what the person sees with `${ui:…}`; ask the instance for a key rather than inventing one.
5. Start with a checkpoint and end with `@end` and a rollback.
6. Put a `@hint` under every check of a lesson, and a `@show` where the task can be demonstrated.
7. Validate with `script:check --file`, which reports unknown verbs and options, broken quotes, references used before their step and unknown labels, and lists the parameters; then run it unguided (`script:run --file … --to-section <n>`) to check what does not need a person.

The packaged lessons are short, complete examples: `run-a-script.weasis` (a tour), `window-level.weasis` (a turn), `quiz-first-steps.weasis` (questions and a task in the interface), `quiz-measure-and-mark.weasis` (tasks on an image with `@data` and `view2d:match`); `skills/weasis/scenarios/guided-lesson.weasis` is a lesson that is also a test.

## Checking and debugging

| Need | Command |
|---|---|
| parse without running | `script:check --file <script>` |
| run as a test | `script:run --file <script> --report <junit.xml> [--keep-going]` |
| play a part | `--from-section <n> --to-section <m>`, or `--from`/`--to` by step |
| play it unattended | `script:run --guided --pace auto --file <script>` |
| bound the time | `--step-timeout <s>`, `--timeout <s>` |
| see the bar | `guide:info` |
| keep the display as it failed | `--keep` |
| check a file a step wrote | `script:file --path <file>` |

The code is in `org.weasis.core.api.command` of the launcher (`ScriptParser`, `ScriptRunner`, `ScriptValues`, `ScriptExpectation`) for the language, and in `org.weasis.core.ui.guide` of the core (`GuideCommands`, `GuideService`, `GuideLessons`, `LessonTexts`, `QuizResult`) for the guide bar, the lessons and the quizzes.
