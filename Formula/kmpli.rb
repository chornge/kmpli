class Kmpli < Formula
  desc "Create Kotlin Multiplatform projects from the terminal, no IDE or JVM"
  homepage "https://github.com/chornge/kmpli"
  version "1.8.1"
  license "Apache-2.0"

  on_macos do
    if Hardware::CPU.arm?
      url "https://github.com/chornge/kmpli/releases/download/v1.8.1/kmpli-macos-arm64"
      sha256 "d92519e4317d5f91db6c7f9aec0cbbd1a405e799375707967a3d8e292b20c870"
    else
      url "https://github.com/chornge/kmpli/releases/download/v1.8.1/kmpli-macos-x64"
      sha256 "55d9e2bfeb3e47535351b3a166fe4be2e2928dff110d3c5c96627b56889d52d7"
    end
  end

  on_linux do
    if Hardware::CPU.arm?
      url "https://github.com/chornge/kmpli/releases/download/v1.8.1/kmpli-linux-arm64"
      sha256 "db6691142c00ae2e8bd4fcb285ed4eb0189dc2c158ae40d2184007fa3959f720"
    else
      url "https://github.com/chornge/kmpli/releases/download/v1.8.1/kmpli-linux-x64"
      sha256 "ada3816c280fa8617a022f5d6d2d52da010c87c25492e080291c4fe73ecf22ea"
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
