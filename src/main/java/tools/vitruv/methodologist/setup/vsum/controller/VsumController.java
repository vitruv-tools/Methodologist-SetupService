package tools.vitruv.methodologist.setup.vsum.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tools.vitruv.methodologist.setup.vsum.service.VsumBuildRequest;
import tools.vitruv.methodologist.setup.vsum.service.VsumProjectBuildService;
import tools.vitruv.methodologist.setup.vsum.service.VsumValidationResult;
import tools.vitruv.methodologist.setup.vsum.service.VsumValidationService;
import tools.vitruv.methodologist.setup.vsum.service.project.ProjectLayout;

/** REST API for VSUM project generation, packaging, and validation. */
@RestController
@RequestMapping("/api/vsum")
@RequiredArgsConstructor
@Tag(name = "VSUM", description = "VSUM project generation endpoints")
public class VsumController {

  private static final String ARTIFACTS_FILENAME = "vsum-artifacts.zip";

  private final VsumProjectBuildService vsumProjectBuildService;
  private final VsumValidationService vsumValidationService;

  /**
   * Builds a VSUM from the uploaded files and returns the generated project as a zip archive.
   *
   * @param metamodelFiles Ecore metamodels
   * @param reactionFiles Reactions consistency specifications
   * @param constraintFiles VitruvOCL constraints
   * @param viewFiles NeoJoin view definitions
   * @return zip file response containing the generated project
   */
  @PostMapping(value = "/build", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Build VSUM project",
      description =
          "Generates genmodels from the metamodels, generates a VSUM project following the"
              + " Methodologist Template, builds and smoke-tests it with Maven, and returns the"
              + " project sources as a zip archive",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Project built successfully",
            content = @Content(mediaType = "application/zip")),
        @ApiResponse(responseCode = "400", description = "Invalid input files"),
        @ApiResponse(responseCode = "422", description = "The generated VSUM does not build"),
        @ApiResponse(responseCode = "504", description = "The build timed out")
      })
  public ResponseEntity<byte[]> buildProject(
      @Parameter(description = "Ecore metamodel files", required = true)
          @RequestPart("metamodelFiles")
          List<MultipartFile> metamodelFiles,
      @Parameter(description = "Reactions files")
          @RequestPart(value = "reactionFiles", required = false)
          List<MultipartFile> reactionFiles,
      @Parameter(description = "VitruvOCL constraint files")
          @RequestPart(value = "constraintFiles", required = false)
          List<MultipartFile> constraintFiles,
      @Parameter(
              description = "NeoJoin view definitions (.nj); each becomes a view type of the VSUM")
          @RequestPart(value = "viewFiles", required = false)
          List<MultipartFile> viewFiles) {
    VsumBuildRequest request =
        VsumBuildRequest.fromMultipart(metamodelFiles, reactionFiles, constraintFiles, viewFiles);
    byte[] archive = vsumProjectBuildService.buildProjectArchive(request);
    return attachment(archive, "application/zip", generateArchiveFilename());
  }

  /**
   * Builds a VSUM from the uploaded files and returns its executable jar-with-dependencies.
   *
   * @param metamodelFiles Ecore metamodels
   * @param reactionFiles Reactions consistency specifications
   * @param constraintFiles VitruvOCL constraints
   * @param viewFiles NeoJoin view definitions
   * @return response containing the built VSUM jar
   */
  @PostMapping(value = "/jar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Build VSUM jar",
      description =
          "Same as /build, but returns the executable VSUM jar-with-dependencies, which hosts the"
              + " VSUM in a Vitruvius server",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Jar built successfully",
            content = @Content(mediaType = "application/java-archive")),
        @ApiResponse(responseCode = "400", description = "Invalid input files"),
        @ApiResponse(responseCode = "422", description = "The generated VSUM does not build"),
        @ApiResponse(responseCode = "504", description = "The build timed out")
      })
  public ResponseEntity<byte[]> buildJar(
      @Parameter(description = "Ecore metamodel files", required = true)
          @RequestPart("metamodelFiles")
          List<MultipartFile> metamodelFiles,
      @Parameter(description = "Reactions files")
          @RequestPart(value = "reactionFiles", required = false)
          List<MultipartFile> reactionFiles,
      @Parameter(description = "VitruvOCL constraint files")
          @RequestPart(value = "constraintFiles", required = false)
          List<MultipartFile> constraintFiles,
      @Parameter(
              description = "NeoJoin view definitions (.nj); each becomes a view type of the VSUM")
          @RequestPart(value = "viewFiles", required = false)
          List<MultipartFile> viewFiles) {
    VsumBuildRequest request =
        VsumBuildRequest.fromMultipart(metamodelFiles, reactionFiles, constraintFiles, viewFiles);
    byte[] jar = vsumProjectBuildService.buildProjectJar(request);
    return attachment(jar, "application/java-archive", ProjectLayout.VSUM_JAR_FILENAME);
  }

  /**
   * Builds a VSUM from the uploaded files and returns a zip archive with its executable jar and, if
   * the impact analysis is enabled, its analysis report or the warnings why there is none.
   *
   * @param uploads the uploaded files, with the same parts as {@code /build}
   * @return zip file response with {@code vsum.jar}, {@code impact-analysis.json}, and {@code
   *     warnings.json}
   */
  @PostMapping(
      value = "/artifacts",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
      produces = "application/zip")
  @Operation(
      summary = "Build VSUM artifacts",
      description =
          "Same build as /jar, followed by the impact analysis of the reactions if"
              + " setup.vsum.impact-analysis.enabled is set. Returns a zip archive with vsum.jar,"
              + " impact-analysis.json if the analysis wrote a report, and warnings.json with the"
              + " reasons if it did not. The analysis never fails the build; when it is disabled,"
              + " the archive only contains vsum.jar",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "VSUM built successfully, with or without its analysis",
            content = @Content(mediaType = "application/zip")),
        @ApiResponse(responseCode = "400", description = "Invalid input files"),
        @ApiResponse(responseCode = "422", description = "The generated VSUM does not build"),
        @ApiResponse(responseCode = "504", description = "The build timed out")
      })
  public ResponseEntity<byte[]> buildArtifacts(@ModelAttribute VsumUploads uploads) {
    byte[] archive = vsumProjectBuildService.buildArtifactsArchive(uploads.toRequest());
    return attachment(archive, "application/zip", ARTIFACTS_FILENAME);
  }

  /**
   * Checks the uploaded files like a build does before Maven runs, without building them.
   *
   * @param metamodelFiles Ecore metamodels
   * @param reactionFiles Reactions consistency specifications
   * @param constraintFiles VitruvOCL constraints
   * @param viewFiles NeoJoin view definitions
   * @return whether the project is valid, and its problems
   */
  @PostMapping(
      value = "/validate",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Validate VSUM project",
      description =
          "Runs the checks /build runs before Maven, without generating a project or running"
              + " Maven, and returns the problems found. Invalid projects are reported with 200"
              + " and valid: false. Validations do not use the build slots, so they never wait"
              + " for running builds",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Validation result, also for invalid projects",
            content = @Content(mediaType = "application/json")),
        @ApiResponse(responseCode = "400", description = "Malformed request")
      })
  public VsumValidationResult validateProject(
      @Parameter(description = "Ecore metamodel files", required = true)
          @RequestPart("metamodelFiles")
          List<MultipartFile> metamodelFiles,
      @Parameter(description = "Reactions files")
          @RequestPart(value = "reactionFiles", required = false)
          List<MultipartFile> reactionFiles,
      @Parameter(description = "VitruvOCL constraint files")
          @RequestPart(value = "constraintFiles", required = false)
          List<MultipartFile> constraintFiles,
      @Parameter(
              description = "NeoJoin view definitions (.nj); each becomes a view type of the VSUM")
          @RequestPart(value = "viewFiles", required = false)
          List<MultipartFile> viewFiles) {
    VsumBuildRequest request =
        VsumBuildRequest.fromMultipart(metamodelFiles, reactionFiles, constraintFiles, viewFiles);
    return vsumValidationService.validate(request);
  }

  private ResponseEntity<byte[]> attachment(byte[] content, String mediaType, String filename) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.parseMediaType(mediaType));
    headers.setContentDisposition(
        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build());
    headers.setContentLength(content.length);
    return ResponseEntity.ok().headers(headers).body(content);
  }

  /**
   * Creates a deterministic archive filename prefix for build downloads.
   *
   * @return zip filename
   */
  private String generateArchiveFilename() {
    String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
    return "vsum-project-" + timestamp + ".zip";
  }
}
