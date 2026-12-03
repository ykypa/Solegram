package org.telegram.plugin

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import com.android.build.gradle.internal.res.LinkApplicationAndroidResourcesTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.register
import org.telegram.tasks.GenerateStringResourceIdsAssetTask
import org.telegram.tasks.GenerateLottieMetadataAssetFileTask
import org.telegram.tasks.TelegramStringsTask

/**
 * `telegramApp { apkName = "app.apk" }` in an app module: the file name of every APK it builds.
 */
abstract class TelegramAppExtension {
    abstract val apkName: Property<String>
}

class TelegramBuildAppPlugin : Plugin<Project> {

    private companion object {
        // Last digit of the APK/AAB version code, by the "minApi" flavor.
        val ABI_VERSION_CODES = mapOf("bundleAfat" to 1, "afat" to 9)
    }

    override fun apply(project: Project) {
        val telegramModule = project.project(":TMessagesProj")
        val androidComponents =
            project.extensions.findByType(ApplicationAndroidComponentsExtension::class.java)
                ?: error("Apply com.android.application before org.telegram.build-app-plugin")
        val telegramApp = project.extensions.create("telegramApp", TelegramAppExtension::class.java)

        // Solegram: SOLEGRAM_VERSION_NAME / SOLEGRAM_BUILD (gradle.properties) — only the universal «afat» APK is built
        // (debug + release), named Solegram-<ver>-b<build>-<type>.apk so the OTA updater reads the build from the name.
        val solegramVersion = project.findProperty("SOLEGRAM_VERSION_NAME")?.toString()
        val solegramBuild = project.findProperty("SOLEGRAM_BUILD")?.toString()?.toIntOrNull()

        // Only release is built for every flavor; other build types only for afat.
        androidComponents.beforeVariants { variant ->
            val flavors = variant.productFlavors.map { it.second }
            if (variant.buildType != "release" && "afat" !in flavors) {
                variant.enable = false
            }
            if (solegramBuild != null && ("afat" !in flavors || variant.buildType == "standalone")) {
                variant.enable = false
            }
        }

        androidComponents.onVariants { variant ->
            val flavor = variant.productFlavors.single { it.first == "minApi" }.second
            val abiVersionCode = ABI_VERSION_CODES[flavor]
                ?: error("No version code digit for flavor '$flavor' in ${project.path}")
            val baseVersionCode = project.extensions.getByType(ApplicationExtension::class.java)
                .defaultConfig.versionCode
                ?: error("defaultConfig.versionCode is not set in ${project.path}")
            (variant as ApplicationVariant).outputs.forEach { output ->
                if (solegramBuild != null) {
                    // Telegram reads versionCode % 10 as the ABI/store marker; the Solegram build sits in between so
                    // OTA updates always increase versionCode
                    output.versionCode.set(baseVersionCode * 1000 + solegramBuild * 10 + abiVersionCode)
                    output.outputFileName.set("Solegram-" + solegramVersion + "-b" + solegramBuild + "-" + variant.buildType + ".apk")
                } else {
                    output.versionCode.set(baseVersionCode * 10 + abiVersionCode)
                    if (telegramApp.apkName.isPresent) {
                        output.outputFileName.set(telegramApp.apkName)
                    }
                }
            }
        }

        androidComponents.onVariants { variant ->
            val suffix = variant.name.replaceFirstChar { it.uppercase() }

            // Solegram: the user's own font for every Paint the app draws text with (see SolegramFontsInstrumentation)
            variant.instrumentation.transformClassesWith(
                SolegramFontsInstrumentation::class.java,
                com.android.build.api.instrumentation.InstrumentationScope.ALL
            ) {}
            variant.instrumentation.setAsmFramesComputationMode(
                com.android.build.api.instrumentation.FramesComputationMode.COPY_FRAMES
            )

            val task = project.tasks.register<TelegramStringsTask>(
                "generate${suffix}TelegramStrings"
            ) {
                stringsXml.from(
                    telegramModule.fileTree("src/main/res/values") {
                        include("strings.xml")
                    },
                    project.fileTree("src/main/res/values") {
                        include("strings.xml")
                    }
                )

                localizationFiles.from(
                    telegramModule.fileTree("src/main/res") {
                        include("values-*/strings.xml")
                    },
                    project.fileTree("src/main/res") {
                        include("values-*/strings.xml")
                    }
                )

                stringsOutputDir.set(
                    project.layout.buildDirectory.dir(
                        "generated/telegramStrings/${variant.name}/res"
                    )
                )

                assetsOutputDir.set(
                    project.layout.buildDirectory.dir(
                        "generated/telegramStrings/${variant.name}/assets"
                    )
                )

                stableIdsFile.set(
                    project.layout.buildDirectory.file(
                        "generated/telegramStrings/${variant.name}/stable-ids.txt"
                    )
                )

                resourcePackageName.set((variant as ApplicationVariant).applicationId)
            }

            variant.sources.res?.addGeneratedSourceDirectory(
                task,
                TelegramStringsTask::stringsOutputDir
            )

            variant.sources.assets?.addGeneratedSourceDirectory(
                task,
                TelegramStringsTask::assetsOutputDir
            )

            (variant as ApplicationVariant).androidResources.aaptAdditionalParameters.addAll(
                task.flatMap { telegramStringsTask ->
                    telegramStringsTask.stableIdsFile.map { stableIdsFile ->
                        listOf(
                            "--stable-ids",
                            stableIdsFile.asFile.absolutePath
                        )
                    }
                }
            )

            project.tasks.withType(LinkApplicationAndroidResourcesTask::class.java).configureEach {
                if (name == "process${suffix}Resources") {
                    dependsOn(task)

                    doFirst {
                        println("=== $path ===")
                        println("AAPT additional parameters:")
                        aaptAdditionalParameters.get().forEach {
                            println("  $it")
                        }
                    }
                }
            }
        }

        androidComponents.onVariants { variant ->
            val suffix = variant.name.replaceFirstChar { it.uppercase() }
            val task = project.tasks.register<GenerateStringResourceIdsAssetTask>("generate${suffix}StringResourceIdsAsset") {
                runtimeSymbolList.set(variant.artifacts.get(SingleArtifact.RUNTIME_SYMBOL_LIST))
                outputDir.set(project.layout.buildDirectory.dir("generated/stringResourceIds/${variant.name}/assets"))
            }
            variant.sources.assets?.addGeneratedSourceDirectory(task, GenerateStringResourceIdsAssetTask::outputDir)
        }

        androidComponents.onVariants { variant ->
            val suffix = variant.name.replaceFirstChar { it.uppercase() }
            val lottieTask = project.tasks.register<GenerateLottieMetadataAssetFileTask>("generate${suffix}LottieMeta") {
                runtimeSymbolList.set(variant.artifacts.get(SingleArtifact.RUNTIME_SYMBOL_LIST))
                variant.sources.res?.all?.let { layers ->
                    rawResourceDirs.from(
                        telegramModule.fileTree("src/main/res") {
                            include("raw*/*.json")
                        },
                        project.fileTree("src/main/res") {
                            include("raw*/*.json")
                        }
                    )
                }
            }

            variant.sources.assets?.addGeneratedSourceDirectory(lottieTask, GenerateLottieMetadataAssetFileTask::outputDir)
        }
    }
}
