/*
 * Copyright (c) 2019 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package commentator;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.antlr.v4.runtime.misc.Pair;
import org.codavaj.process.docparser.DocParser;
import org.codavaj.type.Type;
import org.codavaj.type.TypeFactory;

import org.openrewrite.ExecutionContext;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;

import com.google.common.collect.Streams;
import vavi.util.Debug;


/**
 * commentator using netflix rewrite (replace comment, refactoring parameter name: wip)
 *
 * <li> netflix rewrite cannot handle comments???
 * <li> jdk version conflict?</li>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (umjammer)
 * @version 0.00 2019/05/10 umjammer initial version <br>
 */
public class RewriteCommentator {

    /** */
    public TypeFactory analyze(String javadocdir, List<String> externalLinks) throws Exception {
Debug.println("analyze start: " + packageFilter);
        DocParser dp = new DocParser();
        dp.setJavadocClassName(packageFilter + "([\\w]+\\.)*[A-Z]\\w+$");
        dp.setJavadocDirName(javadocdir);
        dp.setExternalLinks(externalLinks);
        dp.addProgressListener(System.err::println);

        return dp.process();
    }

    /** regex */
    String packageFilter;

    /**
     *
     * @param args 0: javadocDir, 1: externalLink, 2: sourceDir, 3: outputDir, 4: packageFilter
     */
    public static void main(String[] args) throws Exception {
Debug.println("RewriteCommentator: " + args[0]);
        RewriteCommentator app = new RewriteCommentator();
        app.packageFilter = args[4];
        app.exec(args[0], args[1], args[2], args[3]);
    }

    /** */
    void exec(String javadocDir, String externalLink, String sourceDir, String outputDir) throws Exception {
        List<String> el;
        if (externalLink != null && !externalLink.isEmpty()) {
            el = new ArrayList<>();
            el.add(externalLink);
        } else {
            el = Collections.emptyList();
        }

        TypeFactory tf = analyze(javadocDir, el);

        JavaParser parser = JavaParser.fromJavaVersion().build();
        ExecutionContext ctx = new InMemoryExecutionContext(t -> Debug.println(t.getMessage()));

        for (Type type : tf.getTypes()) {
            Path sourcePath = Paths.get(sourceDir, type.getSourceFilename());
            if (!Files.exists(sourcePath)) {
                System.err.println("SK: " + sourcePath);
                continue;
            }

            List<J.CompilationUnit> cus = parser.parse(Files.readString(sourcePath))
                    .map(J.CompilationUnit.class::cast)
                    .toList();
            if (cus.isEmpty()) continue;
            J.CompilationUnit unit = cus.get(0);

            unit = (J.CompilationUnit) new JavaVisitor<ExecutionContext>() {
                @Override
                public J visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext p) {
                    J.MethodDeclaration mDecl = (J.MethodDeclaration) super.visitMethodDeclaration(method, p);

                    type.getMethod(getSignatureString(mDecl)).ifPresent(m -> Streams.zip(
                            m.getParameterList().stream(),
                            mDecl.getParameters().stream(),
                            Pair::new
                    ).filter(pair -> {
                        if (pair.b instanceof J.Empty) {
                            return false;
                        } else if (pair.b instanceof J.VariableDeclarations) {
                            String name = ((J.VariableDeclarations) pair.b).getVariables().get(0).getSimpleName();
                            return !pair.a.getName().equals(name);
                        } else {
                            System.err.println("?1: " + pair.b);
                            return false;
                        }
                    }).forEach(pair -> {
                        String oldName = ((J.VariableDeclarations) pair.b).getVariables().get(0).getSimpleName();
                        System.err.println("RN: " + "PARAM: " + oldName + " -> " + pair.a.getName() + " \t\t/ " + getSignatureString(mDecl));
                        
                        // Note: In OpenRewrite, renaming a parameter usually involves a separate RenameVariable visitor 
                        // to update all references in the method body.
                    }));

                    return mDecl;
                }

                /** */
                String getSignatureString(J.MethodDeclaration n) {
                    StringBuilder sb = new StringBuilder(n.getSimpleName());
                    sb.append("(");
                    n.getParameters().forEach(p -> {
                        if (p instanceof J.VariableDeclarations) {
                            JavaType t = ((J.VariableDeclarations) p).getType();
                            sb.append(getSignatureStringFromJavaType(t));
                        }
                    });
                    sb.append(")");
                    if (n.getReturnTypeExpression() != null) {
                        JavaType t = n.getReturnTypeExpression().getType();
                        sb.append(getSignatureStringFromJavaType(t));
                    }
                    return sb.toString();
                }

                /** */
                String getSignatureStringFromJavaType(JavaType t) {
                    String name = null;
                    if (t instanceof JavaType.Primitive) {
                        name = ((JavaType.Primitive) t).getKeyword();
                    } else if (t instanceof JavaType.FullyQualified) {
                        JavaType.FullyQualified c = (JavaType.FullyQualified) t;
                        name = c.getFullyQualifiedName();
                    } else {
                        System.err.println("?2: " + t);
                    }
                    return Type.getSignatureString(name);
                }
            }.visit(unit, ctx);

            Path result = Paths.get(outputDir, type.getSourceFilename());
            if (!Files.exists(result.getParent())) {
                Files.createDirectories(result.getParent());
            }
            System.err.println("WR: " + result);
            Files.write(result, unit.printAll().getBytes());
        }
    }
}
