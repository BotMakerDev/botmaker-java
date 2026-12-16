// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.index.nav;

import com.botmaker.java.edit.helpers.AstRewriteHelper;
import com.botmaker.java.index.BotIndex;
import com.botmaker.java.parse.JavaLevel;
import com.botmaker.plugin.api.meta.Migrate;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.AnonymousClassDeclaration;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ConstructorInvocation;
import org.eclipse.jdt.core.dom.EnumConstantDeclaration;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionStatement;
import org.eclipse.jdt.core.dom.FieldAccess;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.IAnnotationBinding;
import org.eclipse.jdt.core.dom.IBinding;
import org.eclipse.jdt.core.dom.IMemberValuePairBinding;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.IPackageBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.MarkerAnnotation;
import org.eclipse.jdt.core.dom.MemberValuePair;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.NormalAnnotation;
import org.eclipse.jdt.core.dom.PrimitiveType;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SimpleType;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.Statement;
import org.eclipse.jdt.core.dom.SuperFieldAccess;
import org.eclipse.jdt.core.dom.SuperMethodInvocation;
import org.eclipse.jdt.core.dom.SuperMethodReference;
import org.eclipse.jdt.core.dom.SwitchCase;
import org.eclipse.jdt.core.dom.ThisExpression;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclarationStatement;
import org.eclipse.jdt.core.dom.TypeLiteral;
import org.eclipse.jdt.core.dom.TypeParameter;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * An element a library marks {@code @Deprecated(forRemoval = true)}, and what its own body says replaces it
 * (2026-12-16): {@code holding(members) { return members(members); }} is the rule {@code self.members(members)}, which
 * a {@link Migrate} method would only write a second time.
 *
 * <p>A body serves when it is one expression (one statement for a {@code void} method, one {@code this(…)} for a
 * constructor, another constant for a constant) that names only what a bot can: public members of public types, in a
 * package the caller says a bot may name, and none leaving too. One that does not serve keeps its {@link #problem()}
 * and the {@link #skeleton()} of the rule its library owes instead. An element marked {@link Migrate.Dropped} is not listed.
 *
 * @param file      the source it is declared in, by its entry's name
 * @param start     the offset of its declaration
 * @param kind      what it is
 * @param owner     its declaring type's qualified name, a type's own
 * @param name      its name; a constructor's is its owner's simple name
 * @param params    the names its body reads its parts by, the receiver first when {@code self}
 * @param types     each one's type, a qualified erasure, in the same order
 * @param self      whether it is reached through a receiver
 * @param body      what a use becomes, written with {@code params} and simple type names; empty with a problem, and
 *                  for a {@code void} method that does nothing
 * @param statement whether {@code body} is a statement
 * @param returns   what it gives, a qualified erasure, or {@code void}
 * @param imports   the types {@code body} names, qualified
 * @param problem   why its body cannot serve, or {@code null}
 * @param rule      the {@code @Migrate} rule naming it, its body left to fill
 */
public record OwnBody(Path file, int start, Migrate.Kind kind, String owner, String name, List<String> params,
                      List<String> types, boolean self, String body, boolean statement, String returns,
                      Set<String> imports, String problem, Rule rule) {

    /**
     * The {@code @Migrate} rule a library owes for an element whose body cannot serve, as a tree a file can take a copy
     * of ({@link JavaLevel#copy}).
     *
     * @param method  the rule, in an {@link AST} of its own, its body empty
     * @param imports the qualified names of the types it writes, {@code Migrate} among them, that a file holding it
     *                imports
     */
    public record Rule(MethodDeclaration method, Set<String> imports) {

        public Rule {
            imports = Collections.unmodifiableSet(new LinkedHashSet<>(imports));
        }
    }

    /** {@link #rule()} on one line, for a person to read. */
    public String skeleton() {
        return rule.method().toString().replaceAll("\\s+", " ").strip();
    }

    /** What a source holding such an element writes: a reason to parse it, never the answer. */
    private static final String MARK = "forRemoval";

    private static final String DROPPED = Migrate.Dropped.class.getCanonicalName();

    public OwnBody {
        params = List.copyOf(params);
        types = List.copyOf(types);
        imports = Set.copyOf(imports);
    }

    /** Whether a use can be rewritten to {@link #body()}. */
    public boolean serves() {
        return problem == null;
    }

    /** Whether {@code source} may declare an element {@link #read} lists. */
    public static boolean mayDeclare(String source) {
        return source.contains(MARK);
    }

    /**
     * Every public or protected element of {@code sources} marked for removal, and each public static member of a type
     * that is, when its body serves.
     *
     * @param sources   a library's sources by entry name ({@code a/b/C.java}); those {@link #mayDeclare} refuses are not
     *                  parsed
     * @param classpath the library's jar, which the other sources are read from, and all it compiles with
     * @param nameable  given the element's package and one its body names, whether a bot may write that name
     */
    public static List<OwnBody> read(Map<String, String> sources, List<String> classpath,
                                     BiPredicate<String, String> nameable) {
        Path root = Path.of("").toAbsolutePath().resolve("own-bodies");
        Map<Path, String> marked = new LinkedHashMap<>();
        sources.forEach((name, text) -> {
            Path at = root.resolve(name).normalize();
            if (mayDeclare(text) && at.startsWith(root)) marked.put(at, text);
        });
        if (marked.isEmpty()) return List.of();
        return BotIndex.uncached(marked, classpath, root).read(units -> {
            List<OwnBody> out = new ArrayList<>();
            units.forEach((file, unit) ->
                    new Reader(root.relativize(file), marked.get(file), nameable, out).read(unit));
            return List.copyOf(out);
        });
    }

    private static boolean forRemoval(IBinding binding) {
        for (IAnnotationBinding mark : binding.getAnnotations()) {
            if (!Deprecated.class.getName().equals(qualified(mark))) continue;
            for (IMemberValuePairBinding pair : mark.getDeclaredMemberValuePairs()) {
                if (pair.getName().equals(MARK) && Boolean.TRUE.equals(pair.getValue())) return true;
            }
        }
        return false;
    }

    private static boolean dropped(IBinding binding) {
        for (IAnnotationBinding mark : binding.getAnnotations()) if (DROPPED.equals(qualified(mark))) return true;
        return false;
    }

    /** Whether {@code type} or one it is nested in is dropped, and its members with it. */
    private static boolean droppedWhole(ITypeBinding type) {
        for (ITypeBinding at = type; at != null; at = at.getDeclaringClass()) if (dropped(at)) return true;
        return false;
    }

    private static String qualified(IAnnotationBinding mark) {
        return mark.getAnnotationType() == null ? "" : mark.getAnnotationType().getQualifiedName();
    }

    private static String erased(ITypeBinding type) {
        return type == null ? "" : type.getErasure().getQualifiedName();
    }

    /** Whether a member is listed: marked itself, or a public static member of a marked type. */
    private enum Wanted { NO, MARKED, STATIC_OF_A_MARKED_TYPE }

    /** One source's elements, read in its bound tree. */
    private record Reader(Path file, String source, BiPredicate<String, String> nameable, List<OwnBody> out) {

        void read(CompilationUnit unit) {
            unit.accept(new ASTVisitor() {
                @Override
                public void preVisit(ASTNode node) {
                    if (node instanceof AbstractTypeDeclaration type) type(type);
                }

                @Override
                public boolean visit(MethodDeclaration method) {
                    method(method);
                    return false;
                }

                @Override
                public boolean visit(FieldDeclaration field) {
                    for (Object each : field.fragments()) field(field, (VariableDeclarationFragment) each);
                    return false;
                }

                @Override
                public boolean visit(EnumConstantDeclaration constant) {
                    constant(constant);
                    return false;
                }
            });
        }

        private static Wanted wanted(IBinding member) {
            if (member == null || member.isRecovered() || dropped(member)) return Wanted.NO;
            ITypeBinding owner = member instanceof IMethodBinding method ? method.getDeclaringClass()
                    : ((IVariableBinding) member).getDeclaringClass();
            if (owner == null || !reachable(owner) || droppedWhole(owner)) return Wanted.NO;
            int modifiers = member.getModifiers();
            if (!Modifier.isPublic(modifiers) && !Modifier.isProtected(modifiers)) return Wanted.NO;
            if (forRemoval(member)) return Wanted.MARKED;
            return Modifier.isPublic(modifiers) && Modifier.isStatic(modifiers) && forRemoval(owner)
                    ? Wanted.STATIC_OF_A_MARKED_TYPE : Wanted.NO;
        }

        private static boolean reachable(ITypeBinding type) {
            for (ITypeBinding at = type; at != null; at = at.getDeclaringClass()) {
                if (!Modifier.isPublic(at.getModifiers())) return false;
            }
            return !type.isLocal() && !type.isAnonymous();
        }

        private void type(AbstractTypeDeclaration type) {
            ITypeBinding binding = type.resolveBinding();
            if (binding == null || !reachable(binding) || !forRemoval(binding) || droppedWhole(binding)) return;
            AST ast = type.getAST();
            add(type, Migrate.Kind.TYPE, binding, binding.getErasure().getName(),
                    Reading.refused("it is a whole type"), false, false, erased(binding), List.of(),
                    List.of(), skeleton(ast, Migrate.Kind.TYPE, binding, "replaced",
                            ast.newSimpleType(ast.newSimpleName("Object")), List.of(), List.of(), false));
        }

        private void constant(EnumConstantDeclaration constant) {
            IVariableBinding binding = constant.resolveVariable();
            if (wanted(binding) != Wanted.MARKED) return;
            ITypeBinding owner = binding.getDeclaringClass();
            AST ast = constant.getAST();
            add(constant, Migrate.Kind.FIELD, owner, binding.getName(),
                    Reading.refused("it is an enum's constant"), false, false, erased(owner), List.of(),
                    List.of(), skeleton(ast, Migrate.Kind.FIELD, owner, binding.getName(), simple(ast, owner),
                            List.of(), List.of(), false));
        }

        private void method(MethodDeclaration method) {
            IMethodBinding binding = method.resolveBinding();
            Wanted wanted = wanted(binding);
            if (wanted == Wanted.NO) return;
            ITypeBinding owner = binding.getDeclaringClass();
            boolean constructor = method.isConstructor();
            boolean self = !constructor && !Modifier.isStatic(binding.getModifiers());
            boolean statement = method.getReturnType2() instanceof PrimitiveType primitive
                    && primitive.getPrimitiveTypeCode() == PrimitiveType.VOID && !constructor;
            String receiver = self ? free(method) : null;
            Reading read = Modifier.isProtected(binding.getModifiers()) ? Reading.refused("it is protected")
                    : constructor ? constructor(method, owner) : body(method, binding, receiver, statement);
            if (wanted == Wanted.STATIC_OF_A_MARKED_TYPE && read.problem() != null) return;
            List<String> params = new ArrayList<>();
            List<String> types = new ArrayList<>();
            if (self) {
                params.add(receiver);
                types.add(erased(owner));
            }
            for (Object each : method.parameters()) {
                params.add(((SingleVariableDeclaration) each).getName().getIdentifier());
            }
            for (ITypeBinding type : binding.getParameterTypes()) types.add(erased(type));
            Migrate.Kind kind = constructor ? Migrate.Kind.CONSTRUCTOR : Migrate.Kind.METHOD;
            AST ast = method.getAST();
            add(method, kind, owner, binding.getName(), read, self, statement,
                    constructor ? erased(owner) : statement ? "void" : erased(binding.getReturnType()), params, types,
                    skeleton(ast, kind, owner, constructor ? "made" : binding.getName(),
                            constructor ? simple(ast, owner) : method.getReturnType2(), method.parameters(),
                            method.typeParameters(), self));
        }

        private void field(FieldDeclaration field, VariableDeclarationFragment fragment) {
            IVariableBinding binding = fragment.resolveBinding();
            Wanted wanted = wanted(binding);
            if (wanted == Wanted.NO) return;
            ITypeBinding owner = binding.getDeclaringClass();
            boolean self = !Modifier.isStatic(binding.getModifiers());
            Reading read;
            if (Modifier.isProtected(binding.getModifiers())) read = Reading.refused("it is protected");
            else if (self || !Modifier.isFinal(binding.getModifiers())) read = Reading.refused("it is no constant");
            else if (!(fragment.getInitializer() instanceof Name name)
                    || !(name.resolveBinding() instanceof IVariableBinding other) || !other.isField()) {
                read = Reading.refused("its value is not another constant");
            } else {
                read = new Filling(source, nameable, binding,owner, null).of(name);
            }
            if (wanted == Wanted.STATIC_OF_A_MARKED_TYPE && read.problem() != null) return;
            add(field, Migrate.Kind.FIELD, owner, binding.getName(), read, self, false, erased(binding.getType()),
                    self ? List.of("self") : List.of(), self ? List.of(erased(owner)) : List.of(),
                    skeleton(field.getAST(), Migrate.Kind.FIELD, owner, binding.getName(), field.getType(), List.of(),
                            List.of(), self));
        }

        private Reading body(MethodDeclaration method, IMethodBinding binding, String receiver, boolean statement) {
            Block block = method.getBody();
            if (block == null) return Reading.refused("it has none");
            if (statement && block.statements().isEmpty()) {
                // An empty method a bot may override is a hook: the call it would lose runs the bot's own code.
                return receiver != null && !Modifier.isFinal(binding.getModifiers())
                        && !Modifier.isFinal(binding.getDeclaringClass().getModifiers())
                        ? Reading.refused("it does nothing, and a bot may override it")
                        : new Reading("", Set.of(), null);
            }
            Statement only = block.statements().size() == 1 ? (Statement) block.statements().getFirst() : null;
            ASTNode root = statement ? only instanceof ExpressionStatement ? only : null
                    : only instanceof ReturnStatement returned ? returned.getExpression() : null;
            if (root == null) return Reading.refused(statement ? "it is not one call" : "it is not one return");
            return new Filling(source, nameable, binding,binding.getDeclaringClass(), receiver).of(root);
        }

        private Reading constructor(MethodDeclaration method, ITypeBinding owner) {
            Block block = method.getBody();
            if (block == null || block.statements().size() != 1
                    || !(block.statements().getFirst() instanceof ConstructorInvocation other)) {
                return Reading.refused("it is not one this(…)");
            }
            if (Modifier.isAbstract(owner.getModifiers())) return Reading.refused("its type is abstract");
            // The use's own type arguments would be lost: new Old<Number>(1) is not new Old<>(1).
            if (owner.getErasure().getTypeDeclaration().isGenericType()) {
                return Reading.refused("its type is generic");
            }
            if (owner.isMember() && !Modifier.isStatic(owner.getModifiers())) {
                return Reading.refused("its type is an inner class");
            }
            return new Filling(source, nameable, method.resolveBinding(), owner, null).of(other);
        }

        private void add(ASTNode node, Migrate.Kind kind, ITypeBinding owner, String name, Reading read, boolean self,
                         boolean statement, String returns, List<String> params, List<String> types, Rule rule) {
            out.add(new OwnBody(file, node.getStartPosition(), kind, erased(owner), name, params, types, self,
                    read.text(), statement, returns, read.imports(), read.problem(), rule));
        }

        /** A name for the receiver that nothing in {@code method} is spelled like. */
        private static String free(MethodDeclaration method) {
            Set<String> taken = new LinkedHashSet<>();
            method.accept(new ASTVisitor() {
                @Override
                public boolean visit(SimpleName name) {
                    taken.add(name.getIdentifier());
                    return false;
                }
            });
            String name = "self";
            for (int i = 2; taken.contains(name); i++) name = "self" + i;
            return name;
        }

        private static Type simple(AST ast, ITypeBinding type) {
            return ast.newSimpleType(ast.newSimpleName(type.getErasure().getName()));
        }

        /** The rule that names the element, its signature written as the element writes it and its body empty. */
        @SuppressWarnings("unchecked")
        private static Rule skeleton(AST source, Migrate.Kind kind, ITypeBinding owner, String name, Type returns,
                                     List<?> parameters, List<?> typeParameters, boolean self) {
            // A tree of its own, so that it outlives the index that read the element and can be copied into a file.
            AST ast = JavaLevel.of(source).newAst();
            Set<String> imports = new LinkedHashSet<>(List.of(Migrate.class.getName(),
                    owner.getErasure().getQualifiedName()));
            List<ASTNode> written = new ArrayList<>(List.of(returns));
            parameters.forEach(each -> written.add((ASTNode) each));
            typeParameters.forEach(each -> written.add((ASTNode) each));
            for (ASTNode node : written) imports.addAll(named(node));
            MethodDeclaration rule = ast.newMethodDeclaration();
            NormalAnnotation mark = ast.newNormalAnnotation();
            mark.setTypeName(ast.newSimpleName(Migrate.class.getSimpleName()));
            TypeLiteral literal = ast.newTypeLiteral();
            literal.setType(simple(ast, owner));
            mark.values().add(pair(ast, "value", literal));
            if (kind != Migrate.Kind.METHOD) {
                mark.values().add(pair(ast, "kind", ast.newName(new String[] {Migrate.class.getSimpleName(),
                        Migrate.Kind.class.getSimpleName(), kind.name()})));
            }
            rule.modifiers().add(mark);
            rule.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.STATIC_KEYWORD));
            rule.setName(ast.newSimpleName(name));
            rule.setReturnType2(JavaLevel.copy(ast, returns));
            for (Object each : typeParameters) rule.typeParameters().add(JavaLevel.copy(ast, (TypeParameter) each));
            if (self) {
                SingleVariableDeclaration receiver = ast.newSingleVariableDeclaration();
                MarkerAnnotation marker = ast.newMarkerAnnotation();
                marker.setTypeName(ast.newName(new String[] {Migrate.class.getSimpleName(),
                        Migrate.Self.class.getSimpleName()}));
                receiver.modifiers().add(marker);
                receiver.setType(simple(ast, owner));
                receiver.setName(ast.newSimpleName("self"));
                rule.parameters().add(receiver);
            }
            for (Object each : parameters) {
                SingleVariableDeclaration parameter = JavaLevel.copy(ast, (SingleVariableDeclaration) each);
                parameter.modifiers().clear();
                rule.parameters().add(parameter);
            }
            rule.setBody(ast.newBlock());
            return new Rule(rule, imports);
        }

        /**
         * The types {@code node} names that a file holding a copy of it imports: each name's first part that binds to
         * a type, by its erasure's qualified name; {@code java.lang}'s, type variables and package-qualified names
         * none.
         */
        private static Set<String> named(ASTNode node) {
            Set<String> out = new LinkedHashSet<>();
            node.accept(new ASTVisitor() {
                @Override
                public boolean visit(QualifiedName name) {
                    Name first = name;
                    while (first instanceof QualifiedName qualified) first = qualified.getQualifier();
                    first.accept(this);
                    return false;
                }

                @Override
                public boolean visit(SimpleName name) {
                    if (name.isDeclaration() || !(name.resolveBinding() instanceof ITypeBinding type)) return false;
                    if (type.isTypeVariable() || type.isPrimitive() || type.isRecovered()) return false;
                    ITypeBinding erased = type.getErasure();
                    IPackageBinding pkg = erased.getPackage();
                    if (pkg != null && pkg.getName().equals("java.lang") && !erased.isMember()) return false;
                    out.add(erased.getQualifiedName());
                    return false;
                }
            });
            return out;
        }

        private static MemberValuePair pair(AST ast, String name, Expression value) {
            MemberValuePair pair = ast.newMemberValuePair();
            pair.setName(ast.newSimpleName(name));
            pair.setValue(value);
            return pair;
        }
    }

    /** A body as a use is written from it, or why it is none. */
    private record Reading(String text, Set<String> imports, String problem) {

        static Reading refused(String why) {
            return new Reading("", Set.of(), why);
        }
    }

    /** One body, rewritten so that a bot's file can hold it: the receiver named, each bare static under its owner. */
    private static final class Filling extends ASTVisitor {

        private final String source;
        private final BiPredicate<String, String> nameable;
        private final IBinding element;
        private final ITypeBinding owner;
        private final String receiver;
        private final Set<String> imports = new LinkedHashSet<>();
        private ASTRewrite rewrite;
        private String problem;

        Filling(String source, BiPredicate<String, String> nameable, IBinding element, ITypeBinding owner,
                String receiver) {
            this.source = source;
            this.nameable = nameable;
            this.element = element instanceof IMethodBinding method ? method.getMethodDeclaration() : element;
            this.owner = owner;
            this.receiver = receiver;
        }

        Reading of(ASTNode root) {
            AST ast = root.getAST();
            rewrite = ASTRewrite.create(ast);
            if (root instanceof ConstructorInvocation other) {
                named(other.resolveConstructorBinding(), "this(…)");
                for (Object argument : other.arguments()) ((ASTNode) argument).accept(this);
                if (problem == null) rewrite.replace(root, made(ast, other), null);
            } else {
                root.accept(this);
            }
            if (problem != null) return Reading.refused(problem);
            String all = AstRewriteHelper.applyRewrite(rewrite, source);
            int from = root.getStartPosition();
            String text = all.substring(from, from + root.getLength() + all.length() - source.length()).strip();
            if (root instanceof ConstructorInvocation) text = text.substring(0, text.lastIndexOf(';')).strip();
            return new Reading(text, imports, null);
        }

        /** {@code this(a, b);} as {@code new Owner(a, b);}. */
        @SuppressWarnings("unchecked")
        private ExpressionStatement made(AST ast, ConstructorInvocation other) {
            ClassInstanceCreation made = ast.newClassInstanceCreation();
            made.setType(ast.newSimpleType(ast.newSimpleName(owner.getErasure().getName())));
            for (Object argument : other.arguments()) {
                made.arguments().add(rewrite.createMoveTarget((ASTNode) argument));
            }
            imports.add(erased(owner));
            return ast.newExpressionStatement(made);
        }

        private void refuse(String why) {
            if (problem == null) problem = why;
        }

        @Override
        public boolean preVisit2(ASTNode node) {
            switch (node) {
                case AnonymousClassDeclaration _, TypeDeclarationStatement _ -> refuse("it declares a class");
                case SuperMethodInvocation _, SuperFieldAccess _, SuperMethodReference _ -> refuse("it names super");
                default -> { }
            }
            return problem == null;
        }

        @Override
        public boolean visit(ThisExpression self) {
            if (self.getQualifier() != null || receiver == null) refuse("it names an enclosing object");
            else rewrite.replace(self, self.getAST().newSimpleName(receiver), null);
            return false;
        }

        @Override
        public boolean visit(ClassInstanceCreation creation) {
            // An anonymous class's own constructor is nobody's to call: its declaration is refused by itself.
            if (creation.getAnonymousClassDeclaration() == null) {
                named(creation.resolveConstructorBinding(), "new " + creation.getType());
            }
            return problem == null;
        }

        @Override
        public boolean visit(SimpleName name) {
            IBinding binding = name.resolveBinding();
            if (binding instanceof IPackageBinding) return false;
            if (name.getIdentifier().equals("var") && name.getParent() instanceof SimpleType) return false;
            named(binding, name.getIdentifier());
            if (problem != null) return false;
            boolean qualified = name.getLocationInParent() == QualifiedName.NAME_PROPERTY
                    || name.getLocationInParent() == FieldAccess.NAME_PROPERTY;
            switch (binding) {
                case ITypeBinding type when !qualified -> imports.add(erased(type));
                case IMethodBinding method when name.getLocationInParent() == MethodInvocation.NAME_PROPERTY
                        && ((MethodInvocation) name.getParent()).getExpression() == null -> {
                    SimpleName under = under(name.getAST(), method, method.getDeclaringClass());
                    if (under != null) {
                        rewrite.set(name.getParent(), MethodInvocation.EXPRESSION_PROPERTY, under, null);
                    }
                }
                case IVariableBinding variable when variable.isField() && !qualified
                        && !(name.getParent() instanceof SwitchCase) -> {
                    AST ast = name.getAST();
                    SimpleName under = under(ast, variable, variable.getDeclaringClass());
                    if (under != null) {
                        rewrite.replace(name, ast.newQualifiedName(under, ast.newSimpleName(name.getIdentifier())),
                                null);
                    }
                }
                default -> { }
            }
            return false;
        }

        /** What a member the body names bare is reached under in a bot: its owner when static, else the receiver. */
        private SimpleName under(AST ast, IBinding member, ITypeBinding declaring) {
            if (Modifier.isStatic(member.getModifiers())) {
                imports.add(erased(declaring));
                return ast.newSimpleName(declaring.getErasure().getName());
            }
            if (receiver == null || !owner.getErasure().isSubTypeCompatible(declaring.getErasure())) {
                refuse("it names an enclosing object");
                return null;
            }
            return ast.newSimpleName(receiver);
        }

        /** Refuses the body when a bot cannot name {@code binding}, written {@code as}. */
        private void named(IBinding binding, String as) {
            if (binding == null || binding.isRecovered()) {
                refuse("it names " + as + ", which does not resolve");
                return;
            }
            switch (binding) {
                case ITypeBinding type -> type(type, as);
                case IMethodBinding method -> member(method.getMethodDeclaration(), method.getDeclaringClass(), as);
                // An array's length is a field no type declares.
                case IVariableBinding variable when variable.isField() && variable.getDeclaringClass() != null ->
                        member(variable.getVariableDeclaration(), variable.getDeclaringClass(), as);
                default -> { }
            }
        }

        private void member(IBinding member, ITypeBinding declaring, String as) {
            if (member.isEqualTo(element)) refuse("it names itself");
            else if (!Modifier.isPublic(member.getModifiers())) refuse("it names " + as + ", which is not public");
            else if (forRemoval(member)) refuse("it names " + as + ", which is deprecated for removal too");
            type(declaring, as);
        }

        private void type(ITypeBinding written, String as) {
            ITypeBinding type = written.isArray() ? written.getElementType() : written;
            if (type.isTypeVariable()) {
                refuse("it names its type parameter " + as);
                return;
            }
            if (type.isPrimitive()) return;
            for (ITypeBinding at = type.getErasure(); at != null; at = at.getDeclaringClass()) {
                String named = at.getName().equals(as) ? as : as + " of " + at.getName();
                if (!Modifier.isPublic(at.getModifiers())) refuse("it names " + named + ", which is not public");
                else if (forRemoval(at)) refuse("it names " + named + ", which is deprecated for removal too");
            }
            String in = packageOf(type);
            if (!nameable.test(packageOf(owner), in)) {
                refuse("it names " + as + " of " + in + ", which is not for a bot");
            }
        }

        private static String packageOf(ITypeBinding type) {
            IPackageBinding in = type.getErasure().getPackage();
            return in == null ? "" : in.getName();
        }
    }
}
