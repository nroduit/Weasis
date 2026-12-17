# Writing scripts, lessons and quizzes

The concepts and the language of `.weasis` scripts (guided runs, captions, lessons, quizzes, assistants, and the rules for a script written by a language model) are an Agent Skill, [skills/weasis-scripts/SKILL.md](../skills/weasis-scripts/SKILL.md), shipped with Weasis next to the `weasis` skill.
It is written for every author of a script, inside or outside this repository, and for an agent that writes one: read it first.
This page holds only what a contributor to this repository needs beyond it.
How scripts are organized as tests is in [testing-with-commands.md](testing-with-commands.md).

## Packaged lessons

The lessons of Weasis are in `weasis-core/src/main/resources/guides`, listed in `index.txt`.
A packaged lesson takes no parameter, plays on what is open (or on its `@data`), and ends with `@end` and a rollback.
It is written in English; each text it shows (title, section titles, captions, hints, choices, the label of its checkpoint) is an entry of `guides/messages.properties`, generated from the scripts and translated on Transifex as the resource `weasis-lessons`.
The key of an entry comes from the lesson name and the English text, so a reworded caption gets a new key and an old translation is never shown for it; a reference in the text is `{0}`, `{1}`… in the entry, and a text made of `${ui:…}` only is not an entry.
After a change of a packaged lesson:

```bash
mvn test -pl weasis-core -Dtest=LessonTextsTest -Dweasis.lessons.update=true
```

The build fails when the messages are out of date, when a lesson has a parameter, does not put the display back or names an unknown label, and when a lesson uses a word to avoid; the smoke suite runs `script:check` on every lesson against a live instance and plays `run-a-script` to its end.
Only packaged lessons are translated: write a site or user lesson in the language of its readers; its `${ui:…}` labels still follow the language of the interface.

The examples of the skill (`skills/weasis-scripts/examples`) are copies of packaged lessons; `GuideLessonsTest` fails when one differs, and the copy is made again.

## Lessons about a plugin

A plugin makes itself usable in scripts through its command namespace, its actions, tool panels, measurement tools and messages, see [plugins.md](plugins.md).
Packaged lessons come only from the jar of the core: a lesson about a plugin ships in the `config/guides` folder of the site, or in the user's `guides` folder.
Check it with `script:check` against an instance that loaded the plugin.

## Code

The code is in `org.weasis.core.api.command` of the launcher (`ScriptParser`, `ScriptRunner`, `ScriptValues`, `ScriptExpectation`) for the language, and in `org.weasis.core.ui.guide` of the core (`GuideCommands`, `GuideService`, `GuideLessons`, `LessonTexts`, `QuizResult`) for the guide bar, the lessons and the quizzes.
