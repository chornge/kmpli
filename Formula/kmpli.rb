class Kmpli < Formula
  desc "Create Kotlin Multiplatform projects from the terminal, no IDE or JVM"
  homepage "https://github.com/chornge/kmpli"
  version "1.8.0"
  license "Apache-2.0"

  on_macos do
    if Hardware::CPU.arm?
      url "https://github.com/chornge/kmpli/releases/download/v1.8.0/kmpli-macos-arm64"
      sha256 "a729bf2e0c98c4a9b3e7be39821156c50f2aef471a40871265122065d4684b06"
    else
      url "https://github.com/chornge/kmpli/releases/download/v1.8.0/kmpli-macos-x64"
      sha256 "8321bd4ffc8a6058c16275b52c916905dc767951b56e6c6db6360d80813413ec"
    end
  end

  on_linux do
    if Hardware::CPU.arm?
      url "https://github.com/chornge/kmpli/releases/download/v1.8.0/kmpli-linux-arm64"
      sha256 "c31b6463db430e2e98b6bd6dd6706d1000348a07d1ff218ec7c8e0bfac39e347"
    else
      url "https://github.com/chornge/kmpli/releases/download/v1.8.0/kmpli-linux-x64"
      sha256 "a02edf4fb4eb46a6d30b2c63c7dda71c8be2296a72f5e312bf7711df8189dd80"
    end
  end

  def install
    binary_name = stable.url.split("/").last
    bin.install binary_name => "kmpli"
  end

  test do
    assert_match "Usage:", shell_output("#{bin}/kmpli --help")
  end
end
