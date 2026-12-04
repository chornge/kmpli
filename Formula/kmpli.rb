class Kmpli < Formula
  desc "Create Kotlin Multiplatform projects from the terminal, no IDE or JVM"
  homepage "https://github.com/chornge/kmpli"
  version "1.9.0"
  license "Apache-2.0"

  on_macos do
    if Hardware::CPU.arm?
      url "https://github.com/chornge/kmpli/releases/download/v1.9.0/kmpli-macos-arm64"
      sha256 "55d41d801bf3bf97b680af0c28c22b2bfb1f5d499441437f3af8342d826f400f"
    else
      url "https://github.com/chornge/kmpli/releases/download/v1.9.0/kmpli-macos-x64"
      sha256 "b0c393c783b253fe62d54aa99faeab5af8a78dc00a979c89542d53e7e8014a88"
    end
  end

  on_linux do
    if Hardware::CPU.arm?
      url "https://github.com/chornge/kmpli/releases/download/v1.9.0/kmpli-linux-arm64"
      sha256 "bed7425561f2074240eb3bd70c8c9314ba6188ae0720c281f5ea29234c5b7545"
    else
      url "https://github.com/chornge/kmpli/releases/download/v1.9.0/kmpli-linux-x64"
      sha256 "b511fca454e8972742e55f86dd393a292254f982b40167ec612ebb10ce81a8ef"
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
