package tools.vitruv.methodologist.setup.vsum.service.project;

import java.nio.file.Path;

/**
 * Names and paths of the generated VSUM project. The layout mirrors the <a
 * href="https://github.com/vitruv-tools/Methodologist-Template">Methodologist Template</a> and is
 * the single source of truth for every generated artifact, so that genmodels, the MWE2 workflow,
 * {@code plugin.xml}, POMs, and the VSUM main class always agree with each other.
 */
public final class ProjectLayout {

  /** Maven groupId of the generated project. */
  public static final String GROUP_ID = "tools.vitruv";

  /** Artifact id of the root project; also the base Java package. */
  public static final String ROOT_ARTIFACT_ID = "tools.vitruv.methodologisttemplate";

  /** Version of the generated project. */
  public static final String VERSION = "0.1.0-SNAPSHOT";

  /**
   * Artifact id of the model module. It is also the Eclipse project name that {@code
   * platform:/resource} URIs in genmodels and the MWE2 workflow resolve against.
   */
  public static final String MODEL_ARTIFACT_ID = ROOT_ARTIFACT_ID + ".model";

  /** Artifact id of the consistency module. */
  public static final String CONSISTENCY_ARTIFACT_ID = ROOT_ARTIFACT_ID + ".consistency";

  /** Artifact id of the VSUM module. */
  public static final String VSUM_ARTIFACT_ID = ROOT_ARTIFACT_ID + ".vsum";

  /**
   * Artifact id of the view type module, which is only generated if NeoJoin view definitions are
   * uploaded. It is also the Eclipse project name its MWE2 workflow resolves against.
   */
  public static final String VIEWTYPE_ARTIFACT_ID = ROOT_ARTIFACT_ID + ".viewtype";

  /** Base package under which EMF generates the metamodel code. */
  public static final String MODEL_BASE_PACKAGE = MODEL_ARTIFACT_ID;

  /** Java package of the generated VSUM main and test classes. */
  public static final String VSUM_PACKAGE = VSUM_ARTIFACT_ID;

  /** Simple name of the generated VSUM main class. */
  public static final String VSUM_MAIN_CLASS = "VSUMExample";

  /**
   * Java package of the utility class the backend generates from the utility methods of a VSUM.
   * Reactions import the class from this package.
   */
  public static final String UTILITY_CLASS_PACKAGE = CONSISTENCY_ARTIFACT_ID + ".utils";

  /** File name of the utility class, the only Java file that can be uploaded with the reactions. */
  public static final String UTILITY_CLASS_FILENAME = "Utility.java";

  /** Package (as resource path) in which reactions and constraints are placed. */
  public static final String CONSISTENCY_RESOURCE_PACKAGE =
      CONSISTENCY_ARTIFACT_ID.replace('.', '/');

  /** Ecore and genmodel directory, relative to the model module. */
  public static final String ECORE_DIRECTORY = "src/main/ecore";

  /** Directory receiving EMF generated code, relative to the model module. */
  public static final String GENERATED_ECORE_SOURCES = "target/generated-sources/ecore";

  /** File name of the executable VSUM jar produced by the build. */
  public static final String VSUM_JAR_FILENAME =
      VSUM_ARTIFACT_ID + "-" + VERSION + "-jar-with-dependencies.jar";

  /** Directory of the model module. */
  public static final String MODEL_MODULE = "model";

  /** Directory of the consistency module. */
  public static final String CONSISTENCY_MODULE = "consistency";

  /** Directory of the view type module. */
  public static final String VIEWTYPE_MODULE = "viewtype";

  /**
   * Directory receiving the view types, metamodels, and genmodels NeoJoin generates from the view
   * definitions, relative to the view type module.
   */
  public static final String GENERATED_NEOJOIN_SOURCES = "target/generated-sources/neojoin";

  /**
   * Artifact id of the analysis module, which runs the impact analysis of the reactions. It is only
   * generated for builds with the analysis and only built with the {@link
   * #IMPACT_ANALYSIS_PROFILE}.
   */
  public static final String ANALYSIS_ARTIFACT_ID = ROOT_ARTIFACT_ID + ".analysis";

  /** Directory of the analysis module. */
  public static final String ANALYSIS_MODULE = "analysis";

  /** Maven profile that adds the analysis module to the build. */
  public static final String IMPACT_ANALYSIS_PROFILE = "impact-analysis";

  /** File name of the report the impact analysis writes, also its name in the artifacts archive. */
  public static final String IMPACT_ANALYSIS_REPORT_FILENAME = "impact-analysis.json";

  private ProjectLayout() {
    throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
  }

  /**
   * Returns the model module directory.
   *
   * @param root project root
   * @return the model module directory
   */
  public static Path modelModule(Path root) {
    return root.resolve(MODEL_MODULE);
  }

  /**
   * Returns the directory holding ecore and genmodel files.
   *
   * @param root project root
   * @return the ecore directory
   */
  public static Path ecoreDirectory(Path root) {
    return modelModule(root).resolve(ECORE_DIRECTORY);
  }

  /**
   * Returns the consistency module directory.
   *
   * @param root project root
   * @return the consistency module directory
   */
  public static Path consistencyModule(Path root) {
    return root.resolve(CONSISTENCY_MODULE);
  }

  /**
   * Returns the directory holding reactions files.
   *
   * @param root project root
   * @return the reactions directory
   */
  public static Path reactionsDirectory(Path root) {
    return consistencyModule(root)
        .resolve("src/main/reactions")
        .resolve(CONSISTENCY_RESOURCE_PACKAGE);
  }

  /**
   * Returns the location of the utility class. The consistency module compiles the reactions
   * directory as Java, so the class is compiled with the reactions, in its package's directory.
   *
   * @param root project root
   * @return the utility class file
   */
  public static Path utilityClassFile(Path root) {
    return consistencyModule(root)
        .resolve("src/main/reactions")
        .resolve(UTILITY_CLASS_PACKAGE.replace('.', '/'))
        .resolve(UTILITY_CLASS_FILENAME);
  }

  /**
   * Returns the directory holding VitruvOCL constraint files. It is a resource root of the
   * consistency module, so constraints are available on the VSUM classpath.
   *
   * @param root project root
   * @return the constraints directory
   */
  public static Path constraintsDirectory(Path root) {
    return consistencyModule(root)
        .resolve("src/main/constraints")
        .resolve(CONSISTENCY_RESOURCE_PACKAGE);
  }

  /**
   * Returns the view type module directory.
   *
   * @param root project root
   * @return the view type module directory
   */
  public static Path viewtypeModule(Path root) {
    return root.resolve(VIEWTYPE_MODULE);
  }

  /**
   * Returns the directory holding the NeoJoin view definitions. The view type module compiles each
   * of them into a view type.
   *
   * @param root project root
   * @return the view definitions directory
   */
  public static Path viewsDirectory(Path root) {
    return viewtypeModule(root).resolve("src/main/neojoin");
  }

  /**
   * Returns the VSUM module directory.
   *
   * @param root project root
   * @return the VSUM module directory
   */
  public static Path vsumModule(Path root) {
    return root.resolve("vsum");
  }

  /**
   * Returns the location of the executable VSUM jar after a successful build.
   *
   * @param root project root
   * @return the jar path
   */
  public static Path vsumJar(Path root) {
    return vsumModule(root).resolve("target").resolve(VSUM_JAR_FILENAME);
  }

  /**
   * Returns the analysis module directory.
   *
   * @param root project root
   * @return the analysis module directory
   */
  public static Path analysisModule(Path root) {
    return root.resolve(ANALYSIS_MODULE);
  }

  /**
   * Returns the location of the impact analysis report after the analysis ran.
   *
   * @param root project root
   * @return the report path
   */
  public static Path impactAnalysisReport(Path root) {
    return analysisModule(root).resolve("target").resolve(IMPACT_ANALYSIS_REPORT_FILENAME);
  }
}
