package tools.vitruv.methodologist.setup.vsum.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.vitruv.methodologist.setup.exception.MethodologistSetupException;
import tools.vitruv.methodologist.setup.messages.ErrorMessages;
import tools.vitruv.methodologist.setup.vsum.service.build.ImpactAnalysisResult;
import tools.vitruv.methodologist.setup.vsum.service.build.ImpactAnalysisRunner;
import tools.vitruv.methodologist.setup.vsum.service.build.MavenBuildFailedException;
import tools.vitruv.methodologist.setup.vsum.service.build.MavenBuildRunner;
import tools.vitruv.methodologist.setup.vsum.service.constraints.ConstraintsProcessor;
import tools.vitruv.methodologist.setup.vsum.service.metamodel.GeneratedMetamodel;
import tools.vitruv.methodologist.setup.vsum.service.metamodel.MetamodelProcessor;
import tools.vitruv.methodologist.setup.vsum.service.problem.BuildOutputParser;
import tools.vitruv.methodologist.setup.vsum.service.problem.BuildProblem.Source;
import tools.vitruv.methodologist.setup.vsum.service.problem.ProjectSources;
import tools.vitruv.methodologist.setup.vsum.service.problem.ProjectSources.SourceFile;
import tools.vitruv.methodologist.setup.vsum.service.problem.VsumBuildException;
import tools.vitruv.methodologist.setup.vsum.service.project.ProjectGenerator;
import tools.vitruv.methodologist.setup.vsum.service.project.ProjectLayout;
import tools.vitruv.methodologist.setup.vsum.service.reactions.ReactionsProcessor;
import tools.vitruv.methodologist.setup.vsum.service.views.GeneratedViewType;
import tools.vitruv.methodologist.setup.vsum.service.views.NeoJoinChecker;
import tools.vitruv.methodologist.setup.vsum.service.views.ViewDefinitionProcessor;

/**
 * Builds a VSUM from a methodologist's metamodels, reactions, constraints, and view definitions.
 *
 * <p>The pipeline validates all inputs before anything is built, generates the genmodels from the
 * metamodels, generates a project following the Methodologist Template, and builds it with Maven,
 * including a smoke test that instantiates the VSUM. The temporary workspace is always deleted.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VsumProjectBuildService {

  /** Prefix of the temporary build workspaces. */
  static final String WORKSPACE_PREFIX = "vsum-build-";

  /** Name of the executable VSUM jar in the archive of {@link #buildArtifactsArchive}. */
  public static final String ARTIFACTS_JAR_ENTRY = "vsum.jar";

  /** Name of the warnings in the archive of {@link #buildArtifactsArchive}, if there are any. */
  public static final String ARTIFACTS_WARNINGS_ENTRY = "warnings.json";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final MetamodelProcessor metamodelProcessor;
  private final ReactionsProcessor reactionsProcessor;
  private final ConstraintsProcessor constraintsProcessor;
  private final NeoJoinChecker neoJoinChecker;
  private final ViewDefinitionProcessor viewDefinitionProcessor;
  private final ProjectGenerator projectGenerator;
  private final MavenBuildRunner mavenBuildRunner;
  private final ImpactAnalysisRunner impactAnalysisRunner;
  private final VsumBuildProperties properties;

  /**
   * Builds the VSUM and returns the generated project as a zip archive (without build output).
   *
   * @param request the build inputs
   * @return the zip archive bytes
   */
  public byte[] buildProjectArchive(VsumBuildRequest request) {
    return build(request, false, (projectRoot, analysis) -> zipProject(projectRoot));
  }

  /**
   * Builds the VSUM and returns its executable jar-with-dependencies.
   *
   * @param request the build inputs
   * @return the jar bytes
   */
  public byte[] buildProjectJar(VsumBuildRequest request) {
    return build(request, false, (projectRoot, analysis) -> readVsumJar(projectRoot));
  }

  /**
   * Builds the VSUM, runs the impact analysis of its reactions if {@code
   * setup.vsum.impact-analysis.enabled} is set, and returns a zip archive with the executable jar
   * ({@value #ARTIFACTS_JAR_ENTRY}), the analysis report ({@value
   * ProjectLayout#IMPACT_ANALYSIS_REPORT_FILENAME}) if there is one, and {@value
   * #ARTIFACTS_WARNINGS_ENTRY} with the reasons if there is none. The analysis never fails the
   * build. Without Reactions files there is nothing to analyse, so it is skipped.
   *
   * @param request the build inputs
   * @return the zip archive bytes
   */
  public byte[] buildArtifactsArchive(VsumBuildRequest request) {
    return build(
        request,
        properties.getImpactAnalysis().isEnabled() && !request.reactions().isEmpty(),
        VsumProjectBuildService::artifactsArchive);
  }

  private byte[] build(
      VsumBuildRequest request, boolean impactAnalysis, ArtifactExtractor extractor) {
    Path workspace = null;
    boolean keepWorkspace = false;
    try {
      workspace = Files.createTempDirectory(WORKSPACE_PREFIX);
      Path projectRoot = workspace.resolve("project");
      Path logDirectory = workspace;
      ProjectSources sources = generateProject(request, projectRoot, impactAnalysis);
      ImpactAnalysisResult analysis;
      try {
        analysis = runBuild(projectRoot, logDirectory, impactAnalysis);
      } catch (MavenBuildFailedException e) {
        throw new VsumBuildException(
            e.getErrorCode(), e.getHeader(), BuildOutputParser.parse(e, sources), e.getStatus());
      }
      return extractor.extract(projectRoot, analysis);
    } catch (MethodologistSetupException e) {
      keepWorkspace = properties.isKeepFailedWorkspaces() || isNotCausedByTheUploads(e);
      throw e;
    } catch (IOException e) {
      keepWorkspace = properties.isKeepFailedWorkspaces();
      throw new MethodologistSetupException(
          VsumErrorCodes.BUILD_ERROR,
          "Failed to build the VSUM project: " + e.getMessage(),
          HttpStatus.INTERNAL_SERVER_ERROR,
          e);
    } finally {
      if (keepWorkspace && workspace != null) {
        log.warn("Keeping workspace of failed VSUM build: {}", workspace);
      } else {
        deleteRecursively(workspace);
      }
    }
  }

  /**
   * Runs the Maven build and, with {@code impactAnalysis}, the analysis in the same build slot.
   * Builds without the analysis run exactly as before.
   */
  private ImpactAnalysisResult runBuild(
      Path projectRoot, Path logDirectory, boolean impactAnalysis) {
    if (!impactAnalysis) {
      mavenBuildRunner.build(projectRoot, logDirectory);
      return ImpactAnalysisResult.notRun();
    }
    return mavenBuildRunner.build(
        projectRoot,
        logDirectory,
        remainingTime -> analyze(projectRoot, logDirectory, remainingTime));
  }

  /** Runs the analysis; an unexpected error becomes a warning, so the built jar is not lost. */
  private ImpactAnalysisResult analyze(
      Path projectRoot, Path logDirectory, Duration remainingTime) {
    try {
      return impactAnalysisRunner.analyze(projectRoot, logDirectory, remainingTime);
    } catch (RuntimeException e) {
      log.error("The impact analysis failed unexpectedly", e);
      return ImpactAnalysisResult.warning("The impact analysis could not be run.");
    }
  }

  /**
   * Failures of the build environment or the service itself are kept for debugging; they are
   * deleted on a later startup (see {@link VsumWorkspaceCleaner}).
   */
  private static boolean isNotCausedByTheUploads(MethodologistSetupException e) {
    return VsumErrorCodes.INTERNAL_ERROR.equals(e.getErrorCode())
        || VsumErrorCodes.BUILD_UNAVAILABLE.equals(e.getErrorCode());
  }

  /**
   * Validates the inputs and writes the complete project, without building it.
   *
   * @param request the build inputs
   * @param projectRoot directory to generate the project into
   * @return where the uploads were placed, to attribute build errors to them
   * @throws IOException when writing the project fails
   */
  ProjectSources generateProject(VsumBuildRequest request, Path projectRoot) throws IOException {
    return generateProject(request, projectRoot, false);
  }

  /**
   * Validates the inputs and writes the complete project, without building it.
   *
   * @param request the build inputs
   * @param projectRoot directory to generate the project into
   * @param impactAnalysis whether to add the analysis module and its profile
   * @return where the uploads were placed, to attribute build errors to them
   * @throws IOException when writing the project fails
   */
  ProjectSources generateProject(VsumBuildRequest request, Path projectRoot, boolean impactAnalysis)
      throws IOException {
    // VsumValidationService runs the checks of these steps without writing; keep both in sync
    List<GeneratedMetamodel> metamodels =
        metamodelProcessor.process(request.metamodels(), projectRoot);
    List<String> specifications =
        reactionsProcessor.process(request.reactions(), metamodels, projectRoot);
    writeUtilityClass(request, projectRoot);
    List<String> constraintResources =
        constraintsProcessor.process(request.constraints(), projectRoot);
    // NeoJoin parses and validates the views; the processor then derives the generated names
    neoJoinChecker.check(request.viewDefinitions(), metamodels);
    List<GeneratedViewType> viewTypes =
        viewDefinitionProcessor.process(request.viewDefinitions(), metamodels, projectRoot);
    projectGenerator.generate(
        projectRoot, metamodels, specifications, constraintResources, viewTypes, impactAnalysis);
    return sources(request, metamodels, constraintResources, viewTypes, projectRoot);
  }

  /** Writes the utility class where the consistency module compiles it with the reactions. */
  private static void writeUtilityClass(VsumBuildRequest request, Path projectRoot)
      throws IOException {
    if (request.utilityClass() == null) {
      return;
    }
    Path file = ProjectLayout.utilityClassFile(projectRoot);
    Files.createDirectories(file.getParent());
    Files.write(file, request.utilityClass().content());
  }

  private static ProjectSources sources(
      VsumBuildRequest request,
      List<GeneratedMetamodel> metamodels,
      List<String> constraintResources,
      List<GeneratedViewType> viewTypes,
      Path projectRoot) {
    ProjectSources sources = new ProjectSources(projectRoot);
    // the metamodel processor returns one entry per upload, in upload order
    for (int i = 0; i < metamodels.size() && i < request.metamodels().size(); i++) {
      GeneratedMetamodel metamodel = metamodels.get(i);
      SourceFile file =
          sources.add(
              Source.METAMODEL,
              ProjectLayout.ecoreDirectory(projectRoot).resolve(metamodel.ecoreFileName()),
              request.metamodels().get(i),
              null);
      for (GeneratedMetamodel.GeneratedPackage generated : metamodel.packages()) {
        String packageInterface = generated.packageInterface();
        sources.addMetamodelPackage(
            packageInterface.substring(0, packageInterface.lastIndexOf('.')), file);
      }
    }
    for (UploadedFile reactions : request.reactions()) {
      String text = reactions.text();
      SourceFile file =
          sources.add(
              Source.REACTIONS,
              ProjectLayout.reactionsDirectory(projectRoot).resolve(reactions.fileName()),
              reactions,
              ReactionsProcessor.uploadedLines(text));
      ReactionsProcessor.segments(ReactionsProcessor.stripComments(text))
          .forEach(segment -> sources.addSegment(segment.name(), file));
    }
    if (request.utilityClass() != null) {
      // uploaded with the reactions, so its problems are attributed to the reactions part
      sources.add(
          Source.REACTIONS,
          ProjectLayout.utilityClassFile(projectRoot),
          request.utilityClass(),
          null);
    }
    for (int i = 0; i < constraintResources.size() && i < request.constraints().size(); i++) {
      UploadedFile constraints = request.constraints().get(i);
      SourceFile file =
          sources.add(
              Source.CONSTRAINTS,
              ProjectLayout.constraintsDirectory(projectRoot).resolve(constraints.fileName()),
              constraints,
              null);
      sources.addConstraintResource(constraintResources.get(i), file);
    }
    // the view definition processor returns one entry per upload, in upload order
    for (int i = 0; i < viewTypes.size() && i < request.viewDefinitions().size(); i++) {
      UploadedFile view = request.viewDefinitions().get(i);
      SourceFile file =
          sources.add(
              Source.VIEWS,
              ProjectLayout.viewsDirectory(projectRoot).resolve(view.fileName()),
              view,
              null);
      sources.addView(viewTypes.get(i).exportName(), viewTypes.get(i).name(), file);
    }
    return sources;
  }

  private static byte[] readVsumJar(Path projectRoot) throws IOException {
    Path jar = ProjectLayout.vsumJar(projectRoot);
    if (!Files.isRegularFile(jar)) {
      throw new MethodologistSetupException(
          VsumErrorCodes.BUILD_ERROR,
          String.format(ErrorMessages.VSUM_JAR_NOT_FOUND, projectRoot.relativize(jar)),
          HttpStatus.INTERNAL_SERVER_ERROR,
          null);
    }
    return Files.readAllBytes(jar);
  }

  /** The jar, the analysis report if there is one, and the warnings if there are any. */
  private static byte[] artifactsArchive(Path projectRoot, ImpactAnalysisResult analysis)
      throws IOException {
    byte[] jar = readVsumJar(projectRoot);
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      addEntry(zip, ARTIFACTS_JAR_ENTRY, jar);
      Optional<byte[]> report = analysis.report();
      if (report.isPresent()) {
        addEntry(zip, ProjectLayout.IMPACT_ANALYSIS_REPORT_FILENAME, report.get());
      }
      if (!analysis.warnings().isEmpty()) {
        addEntry(
            zip, ARTIFACTS_WARNINGS_ENTRY, OBJECT_MAPPER.writeValueAsBytes(analysis.warnings()));
      }
    }
    return bytes.toByteArray();
  }

  private static void addEntry(ZipOutputStream zip, String name, byte[] content)
      throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(content);
    zip.closeEntry();
  }

  /** Zips the project sources, leaving out the {@code target} build output directories. */
  private static byte[] zipProject(Path projectRoot) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes);
        Stream<Path> paths = Files.walk(projectRoot)) {
      for (Path path : paths.sorted().toList()) {
        Path relative = projectRoot.relativize(path);
        if (relative.toString().isEmpty() || isBuildOutput(relative)) {
          continue;
        }
        String entryName = relative.toString().replace('\\', '/');
        if (Files.isDirectory(path)) {
          zip.putNextEntry(new ZipEntry(entryName + "/"));
        } else {
          zip.putNextEntry(new ZipEntry(entryName));
          Files.copy(path, zip);
        }
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  private static boolean isBuildOutput(Path relative) {
    for (Path segment : relative) {
      if (segment.toString().equals("target")) {
        return true;
      }
    }
    return false;
  }

  private static void deleteRecursively(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> paths = Files.walk(root)) {
      paths
          .sorted(Comparator.reverseOrder())
          .forEach(
              path -> {
                try {
                  Files.deleteIfExists(path);
                } catch (IOException e) {
                  log.warn("Could not delete {}: {}", path, e.getMessage());
                }
              });
    } catch (IOException e) {
      log.warn("Could not clean up workspace {}: {}", root, e.getMessage());
    }
  }

  /** Extracts the response bytes from a successfully built project. */
  @FunctionalInterface
  private interface ArtifactExtractor {
    byte[] extract(Path projectRoot, ImpactAnalysisResult analysis) throws IOException;
  }
}
