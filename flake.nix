{
  description = "CNV Development Environment";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    flake-utils.url = "github:numtide/flake-utils";
    vscode-extensions.url = "github:nix-community/nix-vscode-extensions";
  };

  outputs =
    {
      self,
      nixpkgs,
      flake-utils,
      vscode-extensions,
    }:
    flake-utils.lib.eachDefaultSystem (
      system:
      let
        pkgs = import nixpkgs {
          inherit system;
          config.allowUnfree = true;
        };

        vscode-marketplace = vscode-extensions.extensions.${system}.vscode-marketplace;

        isolated-vscode = pkgs.vscode-with-extensions.override {
          vscodeExtensions =
            (with pkgs.vscode-extensions; [
              vscjava.vscode-java-pack
              vscjava.vscode-maven
              redhat.java
              redhat.vscode-xml
              jnoortheen.nix-ide
              vscodevim.vim
              enkia.tokyo-night
            ]);
        };

	      pythonEnv = pkgs.python3.withPackages (ps: with ps; [
          aiohttp
          pandas
          requests
        ]);
      in
      {
        devShells.default = pkgs.mkShell {
          packages = with pkgs; [
            jdk11
            maven
            isolated-vscode
	          pythonEnv
          ];

          JAVA_HOME = "${pkgs.jdk11}";
          LD_LIBRARY_PATH= "${pkgs.lib.makeLibraryPath (with pkgs; [
            llvmPackages.openmp
            libgcc.lib
          ])}";

          shellHook = ''
            echo "☕ Java Maven Dev Environment Active!"
            echo "JDK: $(java --version | head -n 1)"
            echo "Maven: $(mvn --version | head -n 1)"

            echo ""
            echo "💡 Type 'code .' to launch your isolated Java editor."
          '';
        };
      }
    );
}
