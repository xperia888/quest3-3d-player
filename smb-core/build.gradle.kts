import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { alias(libs.plugins.kotlin.jvm) }

group = "io.github.xperia888.vrplayer"
version = "0.1.0"

java {
  sourceCompatibility = JavaVersion.VERSION_17
  targetCompatibility = JavaVersion.VERSION_17
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
  // smbj pulls in BouncyCastle (bcprov) at runtime; we use its BC security provider because
  // Android's JCE has no MD4, which NTLM authentication needs.
  api(libs.smbj)
  // MS-SRVS over DCE/RPC, used only to list a server's shares.
  implementation(libs.dcerpc) { exclude(group = "com.hierynomus", module = "smbj") }
  testImplementation(libs.junit)
}
