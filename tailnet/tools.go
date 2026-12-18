//go:build tools

package tailnode

// gomobile bind needs golang.org/x/mobile/bind in the module's graph.
import _ "golang.org/x/mobile/bind"
