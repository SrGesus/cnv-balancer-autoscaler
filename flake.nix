{
  description = "Java Maven Development Environment";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    vscode-extensions.url = "github:nix-community/nix-vscode-extensions";
  };

  outputs = { self, nixpkgs, vscode-extensions }: 
    let
      system = "aarch64-darwin"; 
      
      pkgs = import nixpkgs {
        inherit system;
        config.allowUnfree = true;
      };

      marketplace = vscode-extensions.extensions.${system}.vscode-marketplace;

      isolated-vscode = pkgs.vscode-with-extensions.override {
        vscodeExtensions = (with pkgs.vscode-extensions; [
          vscjava.vscode-java-pack
          vscjava.vscode-maven
          redhat.java
          redhat.vscode-xml
          jnoortheen.nix-ide
          enkia.tokyo-night
        ]) ++ [
          marketplace.drblury.protobuf-vsc
        ];
      };
    in
    {
      devShells.${system}.default = pkgs.mkShell {
        packages = with pkgs; [
          jdk21     
          maven      
          isolated-vscode 
        ];

        JAVA_HOME = "${pkgs.jdk21}";

        shellHook = ''
          echo "☕ Java Maven Dev Environment Active!"
          echo "JDK: $(java --version | head -n 1)"
          echo "Maven: $(mvn --version | head -n 1)"
          echo "Protoc: $(protoc --version)"
          
          echo ""
          echo "💡 Type 'code .' to launch your isolated Java editor."
        '';
      };
    };
}
