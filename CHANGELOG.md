# Changelog

All notable changes to `botmaker-java`.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this module uses
[semantic versioning](https://semver.org/). `release.sh` refuses to cut a version with no section here.

## [0.8.0] — 2026-12-23

### Added

- `ValueGrammar.components`: every call that gives a type, whichever factory, chain or subtype it is of, for a question
  about all of them.

## [0.7.0] — 2026-12-21

### Added

- `BotAnnotation.FACTS` (2026-12-18): bot-api's `@Facts`, known by what its import resolves to.
- `index.ChoiceReader` (2026-12-18): a `@Choices` class's choices read off its bound tree without running it, each its
  list fact and the list parameter it ranks, or why it does not read; `BotAnnotation.CHOICES`.

### Removed

- `grammar.chains` (2026-12-17): `ChainReader` and `Alike` are gone. `StandIns`, `EnumStandIns`, `ChainSlots` and
  `ChainWriter` move to `grammar.expr`, beside `Chains` (the methods a chain's call may name, `chainType`) and
  `ChainValue` (a chain run to its value, as `ChainReader` ran it). A plugin's stand-in reads back equal to the host's,
  so nothing compares them alike.

### Added

- `OwnBody` (2026-12-16): what a deprecated element's own body says replaces it, written as a bot would write it, or
  why it cannot be, with the `@Migrate` rule owed instead: `OwnBody.Rule`, a `MethodDeclaration` in a tree of its own
  and the imports its types need, read from bindings, so a file can take a copy (`skeleton()` is it on one line).
- `HostExpr.allArgs` (2026-12-16): the arguments of every call of a step, not of the first alone.
- `HostExpr.last` (2026-12-16): which of several calls was written last.

### Changed

- `HostExpr` runs a chain's calls once (2026-12-16), however often its value is asked: `all` asked it again at every
  part it looked through.
- Built against botmaker-studio-api 0.24.0 (was 0.23.0).

### Fixed

- An enum the grammar declares is read by its simple name where its interface is taken (2026-12-16), `State.SELECTED`
  for a `ButtonState`: only a bound or fully written name was.
- `HostExpr.all` finds what a `() -> body` the bot wrote answers (2026-12-16): only a supplier a plugin built was
  looked through, so `.over(() -> Screens.SHOP.selling)` named nothing once read back.

## [0.6.1] — 2026-12-15

### Added

- `ValueTypes.shownName`: a type as a person reads it, every class by its simple name (`List<TwoStepWay>`), for a
  label only.

## [0.6.0] — 2026-12-14

- **A step before a `then` is read** (2026-12-14): `HostExpr.has` and `args` find a step on a type the chain passed
  through, `Need.when(fact).has(a, b)` read for `has`'s arguments on the `Condition` it answers; a method of such a type
  it does not call is absent. An edit still takes only a step of the expression's own type.

- **`HostExpr.all` and `is`** (2026-12-14, plan `2026-12-14-tools-read-expr-parts.md` phase 2): every part of a kind
  is found through a chain's base and arguments and a supplier's body; whether an expression is a kind is told by
  its calls as written before its value, the check `as` already made.

- **An import is a node** (2026-12-14, plan `2026-12-13-plugin-expressions.md` phase 11, the user's call):
  `JavaValue.imports()`, `ValueWriter.Names`, `ValueTypes.node`, `ChainWriter.Spelling.imported` and `HostExpr`'s
  `Constant`, `Parameter` and `MethodRef` carry JDT `Name`s, compared as trees; `ImportManager.addImport` takes a
  `Name` (copied into the file's tree) or a `Class`, its `String` form gone. `grammar.ImportNodes` builds one from a
  `Class` (`of`, `all`) or, at an edge only, from a binding's or class file's name (`named`), and compares them.
  `ValueGrammar.imports(Type)` and `ValueTypes.imports(Type)` are gone: `ValueTypes.node` collects them.

- **Nothing reads recorded calls** (2026-12-14, plan `2026-12-13-plugin-expressions.md` phase 9): `ExpressionReader`
  drops the `Chains.woven` and `$named` cases, `ChainWriter` keeps only the edit of an old tree from an `Expr`'s
  pieces, and `ChainReader` reads a bot's chain by calling its methods, overloads tried strict first, a link that
  fails leaving the whole chain unread. A chain type is also one with a static factory answering itself.
- **A run's own value is written by its declared factory, or refused** (2026-12-14, phase 9, spec §5.3):
  `ValueWriter` refuses a chain type's value its factory does not rebuild whole, and `ValueGrammar.unwritable(value)`
  says why, naming the type ("Do has no declared factory, so a Do a run made cannot be written as Java; …").
  `ValueGrammar.initializer(Expr, SourceNode)` writes an expression as a field's fully qualified initialiser.
- **An unchanged argument keeps the bot's spelling** (2026-12-14, phase 9): an `Expr` written over its own tree
  reads each old argument back (`ExprWriter.Reader`) and keeps the node it equals, so `Duration.ofHours(4)` is
  never respelled `ofHours(4L)` and a class the bot named in full stays so.
- **An enum constant reads with no grammar declaring its enum** (2026-12-14, phase 9): `State.SELECTED` where a
  `ButtonState` (an interface the enum implements, sealed or not) or a `State` is taken reads as the constant itself,
  no longer as a bot's constant with no value.

- **A call answering another type ends a chain** (2026-12-14, plan `2026-12-13-plugin-expressions.md` phase 8b):
  `HostExpr.then` adds it as a step, written after the chain and read back by its type; a method reference the host
  found carries the imports it needs (`MethodRef.imports`).
- **A supplier argument is written as a lambda** (2026-12-13, plan `2026-12-13-plugin-expressions.md` phase 8):
  `Expr.supplier(body)` writes `() -> body`, read back as a `Supplier` of the body's value; `HostExpr.parameter()`
  says whether an expression names a parameter.
- **A chain's factory changed keeps the rest as written** (2026-12-13, plan `2026-12-13-plugin-expressions.md`
  phase 7): `ChainWriter` renames in place each call of another name, its receiver kept, when the chain has as many
  calls and every other matches, so `Element.byHolding(…)` made `byContaining(…)` keeps its steps and comments; before,
  any changed call but the last rebuilt the whole chain.
- **`HostExpr.as`, and factories read like steps** (2026-12-13, plan `2026-12-13-plugin-expressions.md` phase 5):
  `as(kind)` gives the same parts as a kind of the type or what it is a kind of, checked by its last call's answer,
  else its value; `has`/`args` of a static factory or constructor read the factory a chain starts with, that very
  class's; `made` by another kind's factory re-resolves each step as that kind's own, refused when it lacks one
  (`ExprMadeTest`, fixture `Act`).
- **`HostExpr.made`** (2026-12-13, plan `2026-12-13-plugin-expressions.md` phase 5): a chain's factory call replaced,
  its steps and their comments kept as written (`ExprMadeTest`).
- **A plugin's value read and written as an `Expr`** (2026-12-13, plan `2026-12-13-plugin-expressions.md` phase 2):
  `grammar.expr` reads the bot's expression with nothing invoked (`ExprReader`: a chain of calls each found by name,
  count and the arguments that fit; a constant, a parameter or fact reference, a method reference, a plain value, or a
  part kept as written) into `HostExpr`, whose edits answer new expressions; `ExprWriter` writes one whole or as an
  edit of the tree it was read from, through `ChainWriter`'s rewrite, which now takes steps (`Piece`) rather than
  recorded calls. `ValueGrammar.expression` and `write(Expr, SourceNode, BotNames)` are the entries; `ExprHost` is the
  contract's `Expr.Host`, by `META-INF/services`. `BotNames.parameter` says which method reference is a parameter.
- **A constant or parameter carries its imports** (2026-12-13, phase 3): `HostExpr.Constant`/`Parameter` hold the
  imports they need written in another file, and `ChainWriter.Spelling.imported` collects them into the write.
- **A chain's last call replaced in place** (2026-12-13): `.first()` on its own line edited into `.last()` stays on
  that line; before, it was rebuilt onto the line before. A longer changed tail is still rebuilt.
- **A chain's calls taken out and added keep the rest as written** (2026-12-13, plan phase 4): `.dragged()` taken out
  of a tree and `.wheel(-3)` added leaves every other call, its comments and line breaks; a list argument
  (`List.of(…)`) is edited element by element, its kept elements as written. Only calls that moved are rebuilt.
  `HostExpr.list` and `elements()` build and read a list; a collection factory's elements read as the parameter's
  element type.
- **A woven chain reads with no type asked** (2026-12-12): a bot's constant `Pictures.X = new ImageTemplate(…).at(…)`
  read nothing once declared links were removed, so every `Button.of(Pictures.X)` read as `of(Caption)` holding
  nothing and the host's map showed no picture, marker or look. The chain's head now names the woven type its links
  run on, and of a link's overloads one that read an argument only as a `$named` reference is taken last.
- **A stand-in from a plugin's copy of this module is one** (2026-12-12, plan `2026-12-11-press-first-of.md`
  phase 3): a plugin's loader holds its own `StandIns`, so the SDK's `SignIn::twoStepWays` was no stand-in to the
  host's copy and the whole chain fell back to its declared factory; `StandIns.source` and equality now know a
  stand-in of either copy. `Alike.same` compares a value a plugin built with the one read back part by part, a
  stand-in enum by its class's simple name.
- **`EnumStandIns`** (2026-12-12, plan `2026-12-11-press-first-of.md` phase 2): a constant of the bot's own enum,
  which a host cannot load, stood in for by a class made from the enum's binary name and constant names
  (`java.lang.classfile`, one class per declaration, over the platform loader). A plugin's value holding one
  (`Do.pressFirst(…, TwoStepWay.TAP_YES, …)`) is built, read and written like any other; the writer spells it by its
  class's name, the bot's.

- **Declared links gone, constructors read and written as chain heads** (2026-12-12, plan
  `2026-12-11-recorded-chains.md` phase 8): `ExpressionReader`'s linked loop, `ValueWriter.linked` and
  `ValueGrammar.withersOf` are removed; a chain is read and written only by its recorded calls (`grammar.chains`).
  `ChainReader` reads a bare `new X(…)` and `new X(…).link(…)` of a woven class, `ChainWriter` writes such a head
  back, and `ChainSlots` answers a slot's `Executable`. A part's label is its factory parameter's name, else its type's.
  A link's argument is read by the parameter's generic type (`ChainReader.Arguments` takes it), so
  `.places(List.of(Inside.of(…).column(2)))` reads each element with its own links instead of turning opaque.

- **A chain's initializer written over its old text** (2026-12-12, plan `2026-12-12-chain-call-rows.md` phase 4):
  `ValueGrammar.initializer(type, value, old)` writes a woven value as an edit of the chain it was read from, fully
  qualified, so the calls it leaves alone keep their text, comments and lines; any other value is written whole.
- **A link's own words** (2026-12-12, plan `2026-12-12-chain-call-rows.md` phase 1): `ChainSlots.Link.says()` and
  `Slot.says()` answer a link's `@Chains.Says` words, blank as none; a closed slot says nothing.
- **A chain's slots and "+ add" from its links** (2026-12-12, plan `2026-12-11-recorded-chains.md` phase 6):
  `ValueGrammar.callsOfInitializer(type, node)` takes a woven chain apart one call at a time
  (`grammar.chains.ChainSlots.Slot`): a slot per call the bot wrote, named by its method, each argument typed by the
  method's parameter (a varargs element by its component), an opaque call a closed slot kept as its text; a chain on
  a bot's constant starts at its first link. `ValueGrammar.links(type)` lists the links a value may take next, one
  entry per overload labelled by its parameter types (`needs(Mark…)`, `needs(Condition…)`); factories and accessors
  are not offered.

- **Chains read and written for every SDK shape** (2026-12-12, plan `2026-12-11-recorded-chains.md` phase 5):
  `StandIns` stand in for every lambda and method reference a chain holds, so a plugin keeps no holder of its own
  (the SDK's `NamedCondition`, `NamedParameter`, `NamedComponent`, `NamedMethod` went); two stand-ins of one text are
  equal whatever interface each answers. A lambda of no parameter, such as `() -> Screens.ARENA.fight`, answers its
  body, read lazily as the method's return type, so a plan's `Supplier<Do>` runs. A sealed type is read and written
  through its kinds (`Input` as `Button.of(…)`), and a parameter typed by a type variable, a wildcard or `Enum<?>` is
  written by its value's own class. An edit replaces only the arguments that changed: a chained argument rewritten
  equal to its old text keeps its comments and spelling.

- **Chains written in place** (2026-12-11, plan `2026-12-11-recorded-chains.md` phase 4): `grammar.chains.ChainWriter`
  writes a woven value as the calls it was built by, compacted first (a link called twice is written once, at its
  first place). `ValueGrammar.rewrite(type, value, old, names)` writes it as an edit of `old`, the tree it replaces,
  through `ASTRewrite`: the longest common prefix of calls of the same name stays, a call in it whose arguments changed
  has only them replaced, the rest is rebuilt after the last kept call, so a comment between calls and the author's
  line breaks stay; with no old tree the whole chain is written. A `$named` reference is written as its name, a stand-in
  and an opaque call as their text. A woven value with no calls is not written (unless a declaration still writes it,
  until the declarations go), never guessed as its constructor; `ChainWriter.chainless` gives the sentence ("Act has no
  calls: build it by Act.press(…) and its links."). A chained value is written before any declared component, and
  the reader now reads a woven type by its chain before its declared calls (the phase 3 order flipped). An expression
  parsed alone (a value's stored text) is rewritten over a copy in a unit of its own: `ASTRewrite` needs a unit at the
  root and parents spanning what it edits, which JDT's lone expression lacks.

- **Chains read without declarations** (2026-12-11, plan `2026-12-11-recorded-chains.md` phase 3):
  `grammar.chains.ChainReader` reads a woven plugin type's chain (`Do.press(x).serves(Goals.A).then(Bots.B)`) by
  invoking the plugin's own factory and links, so the value holds its calls (`Chains.of`). An argument reads by the
  grammar, then a nested chain, then a bot's name as the type's `$named` reference, then a lambda, method reference or
  name of a non-sealed interface as a `StandIns` proxy of its text (`Progress::linked`). A link that cannot be read or
  throws on a stand-in is kept as a `Call.Opaque` of its text, spliced into a fresh replay of the value, never into a
  value a factory shares, and the rest of the chain reads; only the first call has to run. Overloads go fixed arity
  first, then narrowest, then `int` before wider primitives. Until the writer writes chains (phase 4), a type a plugin declares is still read by its declaration first, the
  chain reader only after it. A bot's own enum that is not a managed value is loaded by no host today: a constant of
  it reads as a `$named` reference, or as a stand-in. The pom weaves the test fixtures of `grammar.chains.fixture` at
  `process-test-classes`.

- **`Bots.java` has one constant per link** (2026-12-09, plan `2026-12-09-called-bot-copies.md` phase 2):
  `BotsWriter.Pinned` carries the link's name and its `CalledBot` (coordinate and version), and each constant is
  `CalledBot.from("g:a:v")`; two versions of one bot are two constants, each with its builder (`FARM_0_2_0` →
  `farm0_2_0()`). The writer no longer picks names: the pom's link names them.

- `grammar.TypeShape` (2026-12-05, plan `2026-12-04-params-variants.md` phase 6): what a value of a type can be made
  of as a grammar declares it (an enum's constants, a written call's factory and parts, recursively; a JDK type by its
  name), compared by `equals`, never by version: two bots share a plugin parameter only when its type's shapes match.

- `ParamsFitter` is `ParamDeclarations` (2026-12-04): it no longer fits `params/` to `starting-params/` (`STARTING`,
  `onDisk`, `over`, `fit`, `withValue`, `withStartingValue`, `Fitted` and `ParamValues.withRunsValues` are gone) and
  keeps what a group is to the tree (`PARAMS`, `keptOn`, `isGroup`, `isParameter`, `parameters`). `renameTarget` and `renameRule` went too (2026-12-04): a renamed parameter keeps its
  id, so its group carries no rename rule.

- `DeclaredInputs` reads what a bot's `@Param` declarations let a caller set (a key, a type, why not), and names
  the builder's setters; since phase 5b the key is the parameter's `ParamKey`, read by the host's `keyOf`, and a
  parameter with no id has no setter; `BotsWriter` writes its builders from them. `TakesWriter` is gone: nothing is generated in
  the called bot (spec `2026-12-04-per-run-values-design.md`).

### Removed

- `BotAnnotation.PARAM_FROM_CALLER` (2026-12-03): bot-api's `@Param.FromCaller` is gone, so the entry below is void.
- With it, `TakesWriter` and `BotsWriter` write a setter of any type (generics, arrays), and `TypeNodes.wholeName`
  spells a type with every class whole.

### Added

- `BotAnnotation.PARAM_FROM_CALLER` (2026-12-03): bot-api's `@Param.FromCaller`, a parameter a called bot takes from
  its caller.

- **`BlockCatalog.CALL_BOT`** (2026-12-02): *Call a Bot*, a built-in block writing bot-api's `Calls.call(Bots.X)`,
  offered whatever a bot's plugins, since calling a bot is bot-api's, not a plugin's.
- **`ShortNames.fittedTo(value, unit)`** (2026-12-01): a value as it may be written into one file, each class it
  imports whose simple name the file declares a type of, a member type too, written in full and not imported.

### Changed

- Built against botmaker-studio-api 0.23.0 (was 0.22.0).

## [0.5.0] — 2026-11-30

### Added

- **`ParamsFitter.renameRule`** (2026-11-29, plan `2026-11-29-bot-calls-local.md` phase 9): the rename rule
  `renameTarget` reads, written as a tree, beside its reader; the core's parameter rename and a called bot's update
  both write it.
- **`edit.BotsWriter`** (2026-11-29, plan `2026-11-29-bot-calls-local.md` phase 5): the text of a bot's
  `<base>.calls.Bots`, one `public static final CalledBot` per bot its pom links, named UPPER_SNAKE after the
  artifactId (`botmaker-google-sign-in` → `BOTMAKER_GOOGLE_SIGN_IN`; a second bot of one name takes its owner's),
  built as a JDT tree.

- **An import is no reason to keep a file** (2026-11-28): `TypeDelete.refusal` no longer counts another file's import
  of what the file declares, and `TypeDelete.withoutImportsOf` gives those files without the import, to write with
  the delete.

- A record no plugin declares, a shape of the bot's own, is written as its canonical constructor over its
  components, each by its declared type: `new Shapes.RecentApp("Brave", "2 days ago")`, in a `List.of(…)` too. A
  run keeps rows it read into the bot's private params this way.

### Fixed

- **A plugin's value written replaces an import of the same simple name** (2026-11-29):
  `ImportManager.addImportReplacing` removes a single import of another type named as the one it adds, which would
  collide; a plugin's type that moved package (the SDK's `NeedsYou`) left the bot's file importing both after a
  screen's setup was written. Plain `addImport`, for code the user writes, removes nothing.

### Changed

- Built against botmaker-studio-api 0.22.0 (was 0.20.0).

## [0.4.2] — 2026-11-24

### Changed

- `BotAnnotation`'s comments no longer name `Param.PUBLIC`, which botmaker-studio-api 0.20.0 removes; no behaviour
  changes.
- Built against botmaker-studio-api 0.20.0 (was 0.19.1).

## [0.4.1] — 2026-11-22

### Changed

- Built against botmaker-studio-api 0.19.1 (was 0.19.0).

## [0.4.0] — 2026-11-21

### Changed

- Every file states its license and copyright by REUSE (`REUSE.toml`, `LICENSES/`), every Java source starts with
  its SPDX header, and the `reuse` workflow checks both on each push.
- Licensed under PolyForm Noncommercial 1.0.0, copyright LiQiyeDev: free for any noncommercial use, commercial use
  needs a license from LiQiyeDev. Releases up to v0.3.0 stay CC0 1.0.
- Built against botmaker-studio-api 0.19.0 (was 0.18.0).

## [0.3.0] — 2026-11-16

### Added

- **`grammar.MarkedReturns`** (2026-11-15): reads and rewrites the expression a marked method returns, found by its
  marker and constant (`@SdkRunValue(SdkRunValue.Id.DONE)`), for a run's values of this PC.

- **Pools read off a bot's source** (2026-11-15, spec `2026-11-15-run-claims-design.md` §1): `index.PoolReader` reads
  each pool of a `@Pools` group from its bound tree, with the rules of the contract's `Pool`. It reads the elements as
  the grammar writes them, with their imports; `all(X.class)` reads every constant of an enum or open set, and a
  constant that names another of the set is the same element. It also reads `take`, `each` and `rotate`, and
  resolves `fills` to the parameter's owner, method, descriptor and type. A pool that doesn't read says why and has no
  elements. `BotAnnotation.POOLS` was added, and `ParamsFitter` fits a `@Pools` group as it fits a `@Param` one.

### Changed

- Built against botmaker-studio-api 0.18.0 (was 0.17.1).

## [0.2.1] — 2026-11-13

### Added

- `index.BotIndex.uncached(sources, classpath, root)`: classes that are not the open bot (a plugin's folder of this PC)
  parsed with bindings, neither answered from nor put in the cache, so the bot's own index stays cached.

### Changed

- **`PoolReader` reads a pool that lists nothing yet** (2026-11-16): `Pool.<Hero>of()`, a starting copy's pool,
  reads and deals nothing; `take(k)` is checked against what is listed only when something is.
- Built against botmaker-studio-api 0.17.1 (was 0.17.0).

## [0.2.0] — 2026-11-10

No source changes since v0.1.0; re-released for updated upstream pins.

### Added

- `edit.helpers.BotEntry.of(source)` reads, from a parse, the package and the top-level class that holds the bot's
  `main` (2026-11-09). A comment or a string naming `main` is no entry. When a file does not parse, its tokens decide,
  and a file too broken to keep its type has an entry with no class name (`named()` is false). The core's
  `ProjectConfig` and the cli's `.bmk` reader both use it.
- `edit.BodyInserts.insert` puts a statement on a body's line after a comment through the rewrite's own list
  (2026-11-09). A `TargetSourceRangeComputer` stretches the statement above to the comment's end and starts the one
  below at its own first character. A body of only comments is replaced by those comments and the statement, and a
  comment whose statement above moves past it is written back before the statement, each comment as its own source.

### Changed

- `SourceNode.parse` keeps the last 2048 texts it parsed, so a value read again from the same text is not parsed again
  (2026-11-09). A new JDT parser per value was most of the time a 68-screen map read held Studio's FX thread.
- `BotIndex.over` stamps each classpath jar with one stat instead of two (2026-11-09).
- Built against botmaker-studio-api 0.17.0 (was 0.16.0).

### Removed

- `AstRewriteHelper.applyRewriteAndInsertAt` (2026-11-09): nothing inserts Java as text at an offset any more.

- The grammar reads and writes what a plan is made of (2026-11-06). A varargs link reads its arguments into one list
  part and writes each back. A `Supplier` part reads `() -> expr` as the value it gives, read when asked, and writes
  back as the same lambda. An interface or abstract class with no canonical shape, such as `Goal` or `Retry`, reads by
  the calls that build its kinds. When several links share a name, a part kept as source goes to the first wither that
  takes it, so `.needs(Firestone::eventOn)` is a condition, not a goal.

### Changed

- This pom is the only one that names JDT's version (2026-11-05): the cli and Studio dropped their own declarations.
- Types compared as types (2026-11-05, clean-java phase 10): `grammar.TypeNodes` answers what a printed node used to.
  `same` is `ParamsFitter`'s rule, moved; `writes` compares a node to a spelled type through its file's imports, type
  arguments included; `names` asks for a class whatever its arguments; `isStringArray` takes every spelling of `main`'s
  parameter. So `int x[]`, `int... x` and `int[] x` are one signature key, a bot's own `Duration` is carried rather than
  read as `java.time.Duration`, `new ArrayList<String>()` keeps its arguments, and only `java.util.ArrayList` counts as
  a list. `ResolvedType.ofWritten` names a type with no binding, so a bare `Integer` is a number. `SignatureType` has
  `comparedName` (whole, from `ValueTypes.wholeName`), `Kept` gains it, and `MethodSignatures.signatureTypeOf` reads a
  node or the chooser's `ResolvedType`.
- Reading through the tree (2026-11-05, clean-java phase 9): `NumberLiterals.typeName` is the one answer to a number
  literal's type, so `0xE` and `0xFF` are `int`, where `ProjectAnalyzer` and `SignatureMigration` each called them
  `double` or `float`. `ImportManager` reads a file with no tree yet from a parse of its text, so a line inside a text
  block is no `package`. `FileTypeDetector.isJvmMain` (from `StatementPlacement`) and `holdsJvmMain` say where a bot
  starts; `parse.SourceTokens` reads a file that does not parse, whose tree may have lost code.
- `Precedence` also parenthesises a non-primary at a qualified name's qualifier, a method reference's receiver and an
  `outer.new` (2026-11-05): the `@Migrate` engine fills a rule's body through it.
- `AstRewriteHelper.applyRewrite` and `applyRewriteAndInsertAt` throw `RewriteFailed`, with a sentence and the cause,
  when a rewrite cannot be applied to the text handed in (2026-11-05). They printed the stack trace and returned that
  text, which every caller took for an edit that changed nothing.

### Added

- `edit.helpers.CommentText` (2026-11-05): text written so it stays a comment. `written` gives a line or block comment;
  `inside` makes text safe in a block or doc comment. `*/` becomes `* /` and `\u` becomes `\ u`, the only changes.
- `JavaValue.detached`: an expression read out of a file, copied into a tree of its own with its offsets moved onto its
  own text, so a value kept past the file's parse pins neither the file's tree nor its text, and still shows each part
  as written. `JavaValue.written()` hands that text on whenever the node's offsets index it (2026-11-05).

- The module (2026-11-04): the value grammar and `SourceParser` moved from `botmaker-plugin-host`
  (`com.botmaker.plugin.host.grammar` is now `com.botmaker.java.grammar`), with their history at
  `botmaker-plugin-host@df71893`. `JavaLayersTest` keeps it free of UI and hosts, with one parser.
- `com.botmaker.java.parse.SourceSet` (2026-11-04): the read-only view of a project's sources, its files, their text
  and trees, its classpath and source root. `parsedUnit` parses and keeps a file's tree, `ownerOf` and `freshValue` give
  what the bound libraries claim of a name and seed for a type.
- `com.botmaker.java.types`, `index` and `edit` (2026-11-04): Studio's resolved types, `ProjectAnalyzer` over a
  `SourceSet` and a `LibraryIndex`, `ImportManager`, `EditContext`, `BlockId`, `InitializerFactory` and the handlers
  and helpers that need nothing of Studio, moved from `botmaker-studio@cea8a957`. `EnumManipulationHandler.addEnumToClass`
  takes the name and the constants rather than Studio's `EnumDraft`.
- The bot's index and the edits over it (2026-11-04), moved from `botmaker-studio@e0081238`: `parse.BotParser`;
  `index.BotIndex`, `ValueTypeResolver` and `ApiDocsParser`; `index.nav` (`Usages`, `Refactor`, `TypeRename`,
  `TypeDelete`, `TextSearch`); `edit.guard` (`CompileGuard`, `UnusedImports`); `edit.refactor` (`MethodReferences`,
  `ReviewMarks`); `edit.palette`, the palette's block and expression kinds, `ApiDocs` and `TypeNames`; and
  `edit.factories.ExpressionFactory`. `BotIndex` is built over a `SourceSet` or a map of sources; the open project's
  index is its holder's to build.
- `parse.JavaLevel` (2026-11-05): the bot's Java version, read from its pom's `maven.compiler.release` and clamped to
  what JDT supports. `SourceParser`, `SourceFormatter`, `ParamsFitter` and `ParamValues` take it on every entry,
  `SourceSet.level()` carries it, and `BotIndex` and `BotParser` parse at it. Code the level cannot hold (a switch
  expression in a Java 11 bot) is refused with `JavaLevel.TooOld`, whose message names the version; a String
  literal is written as a text block only from Java 15. `JavaLevel.copy` copies a node into a tree of another level,
  which JDT's `ASTNode.copySubtree` refuses: a value built at the newest level lands in a bot on Java 25, and a text
  block in a bot before Java 15 is a plain literal. `JavaLayersTest`: only `JavaLevel` asks JDT for its newest Java
  or calls `copySubtree`.
- The palette model (2026-11-05), moved from `botmaker-studio@b3a90cbe`: `edit.palette`'s `BotType`, `SignatureType`,
  `SignatureTypes`, `FunctionDraft`, `EnumDraft`, `BlockCatalog` and `ExpressionCatalog`; `edit.StatementPlacement`,
  `edit.helpers.MethodSignatures` and `edit.refactor.SignatureMigration`. What reads the bound plugins' types takes a
  `ValueGrammar` (`BotType.values`, `SignatureTypes.of`, `typeOf`, `freshValue`, `MethodSignatures.draftOf`,
  `signatureTypeOf`); a `SignatureType.Typed` carries the default text the grammar gave it when it was picked.

### Fixed

- A default value for a type no project source declares keeps its package and generics (2026-11-04): a
  `Consumer<MatchResult>` slot was enriched to the name `MatchResult>` and its seed threw.

## [0.1.0] — 2026-11-10

### Added

- `edit.helpers.BotEntry.of(source)` reads, from a parse, the package and the top-level class that holds the bot's
  `main` (2026-11-09). A comment or a string naming `main` is no entry. When a file does not parse, its tokens decide,
  and a file too broken to keep its type has an entry with no class name (`named()` is false). The core's
  `ProjectConfig` and the cli's `.bmk` reader both use it.
- `edit.BodyInserts.insert` puts a statement on a body's line after a comment through the rewrite's own list
  (2026-11-09). A `TargetSourceRangeComputer` stretches the statement above to the comment's end and starts the one
  below at its own first character. A body of only comments is replaced by those comments and the statement, and a
  comment whose statement above moves past it is written back before the statement, each comment as its own source.

### Changed

- `SourceNode.parse` keeps the last 2048 texts it parsed, so a value read again from the same text is not parsed again
  (2026-11-09). A new JDT parser per value was most of the time a 68-screen map read held Studio's FX thread.
- `BotIndex.over` stamps each classpath jar with one stat instead of two (2026-11-09).

### Removed

- `AstRewriteHelper.applyRewriteAndInsertAt` (2026-11-09): nothing inserts Java as text at an offset any more.

- The grammar reads and writes what a plan is made of (2026-11-06). A varargs link reads its arguments into one list
  part and writes each back. A `Supplier` part reads `() -> expr` as the value it gives, read when asked, and writes
  back as the same lambda. An interface or abstract class with no canonical shape, such as `Goal` or `Retry`, reads by
  the calls that build its kinds. When several links share a name, a part kept as source goes to the first wither that
  takes it, so `.needs(Firestone::eventOn)` is a condition, not a goal.

### Changed

- This pom is the only one that names JDT's version (2026-11-05): the cli and Studio dropped their own declarations.
- Types compared as types (2026-11-05, clean-java phase 10): `grammar.TypeNodes` answers what a printed node used to.
  `same` is `ParamsFitter`'s rule, moved; `writes` compares a node to a spelled type through its file's imports, type
  arguments included; `names` asks for a class whatever its arguments; `isStringArray` takes every spelling of `main`'s
  parameter. So `int x[]`, `int... x` and `int[] x` are one signature key, a bot's own `Duration` is carried rather than
  read as `java.time.Duration`, `new ArrayList<String>()` keeps its arguments, and only `java.util.ArrayList` counts as
  a list. `ResolvedType.ofWritten` names a type with no binding, so a bare `Integer` is a number. `SignatureType` has
  `comparedName` (whole, from `ValueTypes.wholeName`), `Kept` gains it, and `MethodSignatures.signatureTypeOf` reads a
  node or the chooser's `ResolvedType`.
- Reading through the tree (2026-11-05, clean-java phase 9): `NumberLiterals.typeName` is the one answer to a number
  literal's type, so `0xE` and `0xFF` are `int`, where `ProjectAnalyzer` and `SignatureMigration` each called them
  `double` or `float`. `ImportManager` reads a file with no tree yet from a parse of its text, so a line inside a text
  block is no `package`. `FileTypeDetector.isJvmMain` (from `StatementPlacement`) and `holdsJvmMain` say where a bot
  starts; `parse.SourceTokens` reads a file that does not parse, whose tree may have lost code.
- `Precedence` also parenthesises a non-primary at a qualified name's qualifier, a method reference's receiver and an
  `outer.new` (2026-11-05): the `@Migrate` engine fills a rule's body through it.
- `AstRewriteHelper.applyRewrite` and `applyRewriteAndInsertAt` throw `RewriteFailed`, with a sentence and the cause,
  when a rewrite cannot be applied to the text handed in (2026-11-05). They printed the stack trace and returned that
  text, which every caller took for an edit that changed nothing.

### Added

- `edit.helpers.CommentText` (2026-11-05): text written so it stays a comment. `written` gives a line or block comment;
  `inside` makes text safe in a block or doc comment. `*/` becomes `* /` and `\u` becomes `\ u`, the only changes.
- `JavaValue.detached`: an expression read out of a file, copied into a tree of its own with its offsets moved onto its
  own text, so a value kept past the file's parse pins neither the file's tree nor its text, and still shows each part
  as written. `JavaValue.written()` hands that text on whenever the node's offsets index it (2026-11-05).

- The module (2026-11-04): the value grammar and `SourceParser` moved from `botmaker-plugin-host`
  (`com.botmaker.plugin.host.grammar` is now `com.botmaker.java.grammar`), with their history at
  `botmaker-plugin-host@df71893`. `JavaLayersTest` keeps it free of UI and hosts, with one parser.
- `com.botmaker.java.parse.SourceSet` (2026-11-04): the read-only view of a project's sources, its files, their text
  and trees, its classpath and source root. `parsedUnit` parses and keeps a file's tree, `ownerOf` and `freshValue` give
  what the bound libraries claim of a name and seed for a type.
- `com.botmaker.java.types`, `index` and `edit` (2026-11-04): Studio's resolved types, `ProjectAnalyzer` over a
  `SourceSet` and a `LibraryIndex`, `ImportManager`, `EditContext`, `BlockId`, `InitializerFactory` and the handlers
  and helpers that need nothing of Studio, moved from `botmaker-studio@cea8a957`. `EnumManipulationHandler.addEnumToClass`
  takes the name and the constants rather than Studio's `EnumDraft`.
- The bot's index and the edits over it (2026-11-04), moved from `botmaker-studio@e0081238`: `parse.BotParser`;
  `index.BotIndex`, `ValueTypeResolver` and `ApiDocsParser`; `index.nav` (`Usages`, `Refactor`, `TypeRename`,
  `TypeDelete`, `TextSearch`); `edit.guard` (`CompileGuard`, `UnusedImports`); `edit.refactor` (`MethodReferences`,
  `ReviewMarks`); `edit.palette`, the palette's block and expression kinds, `ApiDocs` and `TypeNames`; and
  `edit.factories.ExpressionFactory`. `BotIndex` is built over a `SourceSet` or a map of sources; the open project's
  index is its holder's to build.
- `parse.JavaLevel` (2026-11-05): the bot's Java version, read from its pom's `maven.compiler.release` and clamped to
  what JDT supports. `SourceParser`, `SourceFormatter`, `ParamsFitter` and `ParamValues` take it on every entry,
  `SourceSet.level()` carries it, and `BotIndex` and `BotParser` parse at it. Code the level cannot hold (a switch
  expression in a Java 11 bot) is refused with `JavaLevel.TooOld`, whose message names the version; a String
  literal is written as a text block only from Java 15. `JavaLevel.copy` copies a node into a tree of another level,
  which JDT's `ASTNode.copySubtree` refuses: a value built at the newest level lands in a bot on Java 25, and a text
  block in a bot before Java 15 is a plain literal. `JavaLayersTest`: only `JavaLevel` asks JDT for its newest Java
  or calls `copySubtree`.
- The palette model (2026-11-05), moved from `botmaker-studio@b3a90cbe`: `edit.palette`'s `BotType`, `SignatureType`,
  `SignatureTypes`, `FunctionDraft`, `EnumDraft`, `BlockCatalog` and `ExpressionCatalog`; `edit.StatementPlacement`,
  `edit.helpers.MethodSignatures` and `edit.refactor.SignatureMigration`. What reads the bound plugins' types takes a
  `ValueGrammar` (`BotType.values`, `SignatureTypes.of`, `typeOf`, `freshValue`, `MethodSignatures.draftOf`,
  `signatureTypeOf`); a `SignatureType.Typed` carries the default text the grammar gave it when it was picked.

### Fixed

- A default value for a type no project source declares keeps its package and generics (2026-11-04): a
  `Consumer<MatchResult>` slot was enriched to the name `MatchResult>` and its seed threw.
