<?xml version="1.0" encoding="UTF-8"?>

<project xmlns="http://maven.apache.org/POM/4.0.0"
  xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
  xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>

  <!--
    Runs the impact analysis of the reactions. The module is only part of the build with the
    [=impactAnalysisProfile] profile, after the other modules were built:
      mvn -P [=impactAnalysisProfile] -pl [=analysisModule] verify
    The report is written to target/[=impactAnalysisReport].
  -->
  <parent>
    <groupId>[=groupId]</groupId>
    <artifactId>[=rootArtifactId]</artifactId>
    <version>[=version]</version>
  </parent>

  <artifactId>[=analysisArtifactId]</artifactId>
  <packaging>pom</packaging>
  <name>Impact Analysis</name>

  <properties>
    <impact.analysis.version>[=impactAnalysisVersion]</impact.analysis.version>
  </properties>

  <dependencies>
    <!-- the analyser runs in its own JVM with its own Vitruv and EMF versions -->
    <dependency>
      <groupId>tools.vitruv</groupId>
      <artifactId>tools.vitruv.dsls.reactions.analysis</artifactId>
      <version>${impact.analysis.version}</version>
    </dependency>
    <!--
      Only the jars of the model and consistency modules, without their dependencies: the code of
      the metamodels and the classes the reactions use. They are referenced as files because this
      module is built in a separate Maven call, which cannot resolve the other modules.
    -->
    <dependency>
      <groupId>[=groupId]</groupId>
      <artifactId>[=modelArtifactId]</artifactId>
      <version>${project.version}</version>
      <scope>system</scope>
      <systemPath>${project.basedir}/../model/target/[=modelArtifactId]-${project.version}.jar</systemPath>
    </dependency>
    <dependency>
      <groupId>[=groupId]</groupId>
      <artifactId>[=consistencyArtifactId]</artifactId>
      <version>${project.version}</version>
      <scope>system</scope>
      <systemPath>${project.basedir}/../consistency/target/[=consistencyArtifactId]-${project.version}.jar</systemPath>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <plugin>
        <groupId>org.codehaus.mojo</groupId>
        <artifactId>exec-maven-plugin</artifactId>
        <executions>
          <!-- inherited from the build parent; this module has no workflow to generate code from -->
          <execution>
            <id>execute-mwe2-generate</id>
            <phase>none</phase>
          </execution>
          <execution>
            <id>impact-analysis</id>
            <phase>verify</phase>
            <goals>
              <goal>exec</goal>
            </goals>
            <configuration>
              <executable>java</executable>
              <!-- the compile classpath includes the system-scoped module jars -->
              <classpathScope>compile</classpathScope>
              <arguments>
                <argument>-classpath</argument>
                <classpath/>
                <argument>tools.vitruv.dsls.reactions.analysis.cli.ImpactAnalysisCli</argument>
                <argument>analyze</argument>
                <argument>--reactions</argument>
                <argument>${project.basedir}/../consistency/src/main/reactions</argument>
<#list metamodels as metamodel>
                <argument>--metamodel</argument>
                <argument>${project.basedir}/../model/[=ecoreDirectory]/[=metamodel.ecoreFileName]</argument>
</#list>
                <argument>--output</argument>
                <argument>${project.build.directory}/[=impactAnalysisReport]</argument>
              </arguments>
            </configuration>
          </execution>
        </executions>
      </plugin>
    </plugins>
  </build>
</project>
