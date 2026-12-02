class Kmpli < Formula
  desc "Create Kotlin Multiplatform projects from the terminal, no IDE or JVM"
  homepage "https://github.com/chornge/kmpli"
  version "1.8.2"
  license "Apache-2.0"

  on_macos do
    if Hardware::CPU.arm?
      url "https://github.com/chornge/kmpli/releases/download/v1.8.2/kmpli-macos-arm64"
      sha256 "7fea24d2adebb29972ec343731d3ef7f353aaf49407c324525373822e7c57ded"
    else
      url "https://github.com/chornge/kmpli/releases/download/v1.8.2/kmpli-macos-x64"
      sha256 "68d23f3d1a96f0a1fc9c61f5b2be964f3677bbb1590766bc1b8eff6c9fa9eed7"
    end
  end

  on_linux do
    if Hardware::CPU.arm?
      url "https://github.com/chornge/kmpli/releases/download/v1.8.2/kmpli-linux-arm64"
      sha256 "3af9fc5d10700ac5d13d49e927c5c4f0722cb3e218ba8d78be140a9de57ccad8"
    else
      url "https://github.com/chornge/kmpli/releases/download/v1.8.2/kmpli-linux-x64"
      sha256 "bb92405af2ed329d6ee848ac4077526d2784f848670b13ede9a698731ea79513"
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
