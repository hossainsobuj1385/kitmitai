// Top-level build file where you can add configuration options common to all sub-projects/modules.
// Automatically restore debug.keystore from debug.keystore.base64 after a GitHub clone/download.
run {
  val keystoreFile = layout.projectDirectory.file("debug.keystore").asFile
  val base64File = layout.projectDirectory.file("debug.keystore.base64").asFile
  if (!keystoreFile.exists() && base64File.exists()) {
    val decoded = java.util.Base64.getMimeDecoder().decode(base64File.readText().trim())
    keystoreFile.writeBytes(decoded)
  }
}

plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.google.devtools.ksp) apply false
  alias(libs.plugins.secrets) apply false
  alias(libs.plugins.google.services) apply false
}
