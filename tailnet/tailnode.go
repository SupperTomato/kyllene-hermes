// Package tailnode runs Luna's own tailnet node inside the Android app (tsnet, userspace networking), so the app
// reaches its gateway over the tailnet without the tailnet app and without Android's one VPN slot. Kotlin drives it
// through gomobile: shared/core/src/androidMain/.../transport/TailnetNodeAndroid.kt.
//
// What it carries: only connections Luna itself opens to a tailnet host. Kotlin asks Forward("host:port") for a
// loopback port leading to that host; a connection to that port is served only if its source port was announced
// with Admit just before (Luna's sockets bind, admit, then connect), so another app on the phone can't use the node.
// Targets must be tailnet addresses (100.64.0.0/10, fd7a:115c:a1e0::/48) or MagicDNS names (*.ts.net).
//
// What it keeps: the node's state (its keys and login) in one file under the app's no-backup folder, sealed with
// AES-256-GCM under a key Kotlin keeps in the app's encrypted store. Nothing is uploaded to the tailnet's log
// service.
package tailnode

import (
	"context"
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"runtime/debug"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"tailscale.com/client/local"
	"tailscale.com/envknob"
	"tailscale.com/ipn"
	"tailscale.com/logtail"
	"tailscale.com/net/netmon"
	"tailscale.com/net/tsaddr"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
	"tailscale.com/version"
)

// node is the one running node and what hangs off it.
type node struct {
	srv      *tsnet.Server
	lc       *local.Client
	forwards map[string]*forward
}

var (
	// life serializes Up and Down; state guards the fields below and is never held across a tsnet call (tsnet asks
	// for the interface list while it starts).
	life  sync.Mutex
	state sync.Mutex

	current  *node
	starting bool
	lastErr  string

	// The phone's interfaces as Kotlin last reported them (Android keeps netlink from apps).
	ifaces []netmon.Interface

	// Source ports Luna announced, each good for one connection within admitWindow.
	admitted = map[int]time.Time{}

	once sync.Once
)

const admitWindow = 20 * time.Second

// Up starts the node with its state in dir (created if missing), named hostname on the tailnet. key is the state
// file's 32-byte AES key as hex. A running node is left as it is.
func Up(dir, hostname, key string) (err error) {
	defer caught(&err)
	life.Lock()
	defer life.Unlock()
	state.Lock()
	if current != nil {
		state.Unlock()
		return nil
	}
	starting = true
	lastErr = ""
	state.Unlock()
	defer func() {
		state.Lock()
		starting = false
		if err != nil {
			lastErr = err.Error()
		}
		state.Unlock()
	}()

	once.Do(func() {
		// No log uploads, and the interface list comes from Kotlin.
		envknob.SetNoLogsNoSupport()
		logtail.Disable()
		netmon.RegisterInterfaceGetter(interfaceList)
	})
	sealKey, err := hex.DecodeString(key)
	if err != nil || len(sealKey) != 32 {
		return errors.New("tailnode: the state key must be 32 bytes of hex")
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	// tsnet looks for a log folder even with uploads off; an app has no HOME to find one in.
	logs := filepath.Join(dir, "logs")
	if err := os.MkdirAll(logs, 0o700); err != nil {
		return err
	}
	os.Setenv("TS_LOGS_DIR", logs)

	store, err := openSealedStore(filepath.Join(dir, "node.sealed"), sealKey)
	if err != nil {
		return err
	}
	srv := &tsnet.Server{
		Dir:      dir,
		Hostname: hostname,
		Store:    store,
		Logf:     remember,
		UserLogf: remember,
	}
	if err := srv.Start(); err != nil {
		srv.Close()
		return err
	}
	lc, err := srv.LocalClient()
	if err != nil {
		srv.Close()
		return err
	}
	state.Lock()
	current = &node{srv: srv, lc: lc, forwards: map[string]*forward{}}
	state.Unlock()
	remember("tailnode: up, %s", version.Short())
	return nil
}

// Down stops the node and closes every forward. Its login stays in its folder for the next Up.
func Down() {
	life.Lock()
	defer life.Unlock()
	state.Lock()
	n := current
	current = nil
	state.Unlock()
	if n == nil {
		return
	}
	for _, f := range n.forwards {
		f.ln.Close()
	}
	n.srv.Close()
}

func running() *node {
	state.Lock()
	defer state.Unlock()
	return current
}

// peer is one device of the tailnet as Snapshot lists it.
type peer struct {
	Name   string `json:"name"`
	DNS    string `json:"dns"`
	IP     string `json:"ip"`
	OS     string `json:"os,omitempty"`
	Online bool   `json:"online"`
	// Direct is the address a direct path uses; Relay the relay region when there's none.
	Direct string `json:"direct,omitempty"`
	Relay  string `json:"relay,omitempty"`
}

type snapshot struct {
	// Off, Starting, NeedsLogin, NeedsMachineAuth, Running, Stopped, NoState, or Error.
	State   string   `json:"state"`
	AuthURL string   `json:"authUrl,omitempty"`
	Name    string   `json:"name,omitempty"`
	IP      string   `json:"ip,omitempty"`
	Tailnet string   `json:"tailnet,omitempty"`
	Health  []string `json:"health,omitempty"`
	Peers   []peer   `json:"peers,omitempty"`
	Error   string   `json:"error,omitempty"`
}

// Snapshot is the node's state as JSON: its phase, the login link when it waits for one, its name and address, and
// the tailnet's devices (online ones first).
func Snapshot() (out string) {
	defer caughtJSON(&out)
	state.Lock()
	n, isStarting, failed := current, starting, lastErr
	state.Unlock()
	if n == nil {
		switch {
		case isStarting:
			return toJSON(snapshot{State: "Starting"})
		case failed != "":
			return toJSON(snapshot{State: "Error", Error: failed})
		}
		return toJSON(snapshot{State: "Off"})
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	st, err := n.lc.Status(ctx)
	if err != nil {
		return toJSON(snapshot{State: "Error", Error: err.Error()})
	}
	s := snapshot{State: st.BackendState, AuthURL: st.AuthURL, Health: st.Health}
	if len(st.TailscaleIPs) > 0 {
		s.IP = st.TailscaleIPs[0].String()
	}
	if st.Self != nil {
		s.Name = strings.TrimSuffix(st.Self.DNSName, ".")
	}
	if st.CurrentTailnet != nil {
		s.Tailnet = st.CurrentTailnet.Name
	}
	for _, p := range st.Peer {
		item := peer{
			Name:   p.HostName,
			DNS:    strings.TrimSuffix(p.DNSName, "."),
			OS:     p.OS,
			Online: p.Online,
			Direct: p.CurAddr,
			Relay:  p.Relay,
		}
		if len(p.TailscaleIPs) > 0 {
			item.IP = p.TailscaleIPs[0].String()
		}
		s.Peers = append(s.Peers, item)
	}
	sort.Slice(s.Peers, func(i, j int) bool {
		a, b := s.Peers[i], s.Peers[j]
		if a.Online != b.Online {
			return a.Online
		}
		return a.Name < b.Name
	})
	return toJSON(s)
}

// SignIn asks for a login link; Snapshot shows it as authUrl once the control server sends it.
func SignIn() (err error) {
	defer caught(&err)
	n := running()
	if n == nil {
		return errors.New("tailnode: not running")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	return n.lc.StartLoginInteractive(ctx)
}

// SignOut logs this node out of the tailnet (the tailnet forgets it); the node keeps running, waiting for a login.
func SignOut() (err error) {
	defer caught(&err)
	n := running()
	if n == nil {
		return errors.New("tailnode: not running")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	return n.lc.Logout(ctx)
}

type pingResult struct {
	OK     bool    `json:"ok"`
	Millis float64 `json:"ms,omitempty"`
	Path   string  `json:"path,omitempty"`
	Error  string  `json:"error,omitempty"`
}

// Ping sends a TSMP ping to a tailnet address or MagicDNS name through the tunnel and back, as JSON.
func Ping(target string) (out string) {
	defer caughtJSON(&out)
	n := running()
	if n == nil {
		return toJSON(pingResult{Error: "not running"})
	}
	ip, err := resolve(n, target)
	if err != nil {
		return toJSON(pingResult{Error: err.Error()})
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	res, err := n.lc.Ping(ctx, ip, tailcfg.PingTSMP)
	if err != nil {
		return toJSON(pingResult{Error: err.Error()})
	}
	if res.Err != "" {
		return toJSON(pingResult{Error: res.Err})
	}
	path := res.Endpoint
	if path == "" && res.DERPRegionCode != "" {
		path = "relay " + res.DERPRegionCode
	}
	return toJSON(pingResult{OK: true, Millis: res.LatencySeconds * 1000, Path: path})
}

// SetInterfaces takes the phone's network interfaces as JSON (Kotlin's NetworkInterface list).
func SetInterfaces(list string) {
	var err error
	defer caught(&err)
	type addr struct {
		IP     string `json:"ip"`
		Prefix int    `json:"prefix"`
	}
	type iface struct {
		Name      string `json:"name"`
		Index     int    `json:"index"`
		MTU       int    `json:"mtu"`
		Up        bool   `json:"up"`
		Loopback  bool   `json:"loopback"`
		PointTo   bool   `json:"p2p"`
		Multicast bool   `json:"multicast"`
		Addrs     []addr `json:"addrs"`
	}
	var in []iface
	if json.Unmarshal([]byte(list), &in) != nil {
		return
	}
	out := make([]netmon.Interface, 0, len(in))
	for _, it := range in {
		if it.Name == "" {
			continue
		}
		var flags net.Flags
		if it.Up {
			flags |= net.FlagUp | net.FlagRunning
		}
		if it.Loopback {
			flags |= net.FlagLoopback
		}
		if it.PointTo {
			flags |= net.FlagPointToPoint
		}
		if it.Multicast {
			flags |= net.FlagMulticast | net.FlagBroadcast
		}
		addrs := []net.Addr{}
		for _, a := range it.Addrs {
			ip, perr := netip.ParseAddr(a.IP)
			if perr != nil {
				continue
			}
			if ip.Zone() != "" {
				addrs = append(addrs, &net.IPAddr{IP: ip.AsSlice(), Zone: ip.Zone()})
				continue
			}
			bits := ip.BitLen()
			prefix := a.Prefix
			if prefix < 0 || prefix > bits {
				prefix = bits
			}
			addrs = append(addrs, &net.IPNet{IP: ip.AsSlice(), Mask: net.CIDRMask(prefix, bits)})
		}
		out = append(out, netmon.Interface{
			Interface: &net.Interface{Name: it.Name, Index: it.Index, MTU: it.MTU, Flags: flags},
			AltAddrs:  addrs,
		})
	}
	state.Lock()
	ifaces = out
	state.Unlock()
}

func interfaceList() ([]netmon.Interface, error) {
	state.Lock()
	defer state.Unlock()
	if ifaces == nil {
		return nil, errors.New("tailnode: no interface list yet")
	}
	return append([]netmon.Interface(nil), ifaces...), nil
}

// NetworkChanged tells the node the phone moved to another network (ifname is its default interface now), so it
// looks for paths at once instead of at its next periodic check.
func NetworkChanged(ifname string) {
	var err error
	defer caught(&err)
	if ifname != "" {
		netmon.UpdateLastKnownDefaultRouteInterface(ifname)
	}
	n := running()
	if n == nil {
		return
	}
	if mon, ok := n.srv.Sys().NetMon.GetOK(); ok {
		mon.InjectEvent()
	}
}

// Unstick asks the tunnel for a new path: when traffic stalls with no network change Android saw (a mobile network
// dropped its NAT state), the node's sockets are rebound and its relay and direct paths looked for again.
func Unstick() {
	var err error
	defer caught(&err)
	n := running()
	if n == nil {
		return
	}
	if conn, ok := n.srv.Sys().MagicSock.GetOK(); ok {
		conn.Rebind()
		conn.ReSTUN("luna-stall")
	}
}

// Version is the tailnet library's version.
func Version() string { return version.Short() }

// Admit lets one connection from source port port reach a forward, within the next admitWindow.
func Admit(port int) {
	state.Lock()
	defer state.Unlock()
	now := time.Now()
	for p, at := range admitted {
		if now.Sub(at) > admitWindow {
			delete(admitted, p)
		}
	}
	admitted[port] = now
}

func takeAdmission(port int) bool {
	state.Lock()
	defer state.Unlock()
	at, ok := admitted[port]
	delete(admitted, port)
	return ok && time.Since(at) <= admitWindow
}

// forward is one loopback listener leading to one tailnet host:port.
type forward struct {
	target string
	ln     net.Listener
}

// Forward returns the loopback port that leads to target ("host:port", a tailnet host only), opening it the first
// time.
func Forward(target string) (port int, err error) {
	defer caught(&err)
	host, portText, err := net.SplitHostPort(target)
	if err != nil {
		return 0, err
	}
	if _, err := strconv.Atoi(portText); err != nil {
		return 0, fmt.Errorf("tailnode: bad port in %q", target)
	}
	if !isTailnetHost(host) {
		return 0, fmt.Errorf("tailnode: %s is not on a tailnet", host)
	}
	state.Lock()
	n := current
	if n == nil {
		state.Unlock()
		return 0, errors.New("tailnode: not running")
	}
	if f, ok := n.forwards[target]; ok {
		state.Unlock()
		return f.ln.Addr().(*net.TCPAddr).Port, nil
	}
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		state.Unlock()
		return 0, err
	}
	f := &forward{target: target, ln: ln}
	n.forwards[target] = f
	state.Unlock()
	go f.serve(n)
	return ln.Addr().(*net.TCPAddr).Port, nil
}

func (f *forward) serve(n *node) {
	for {
		c, err := f.ln.Accept()
		if err != nil {
			return
		}
		go f.carry(n, c)
	}
}

func (f *forward) carry(n *node, c net.Conn) {
	defer c.Close()
	defer func() {
		if r := recover(); r != nil {
			remember("tailnode: forward panic: %v\n%s", r, debug.Stack())
		}
	}()
	from, ok := c.RemoteAddr().(*net.TCPAddr)
	if !ok || !from.IP.IsLoopback() || !takeAdmission(from.Port) {
		return
	}
	up, err := dialTailnet(n, f.target)
	if err != nil {
		remember("tailnode: %s: %v", f.target, err)
		return
	}
	defer up.Close()
	done := make(chan struct{}, 2)
	go func() { io.Copy(up, c); closeWrite(up); done <- struct{}{} }()
	go func() { io.Copy(c, up); closeWrite(c); done <- struct{}{} }()
	<-done
	<-done
}

// dialTailnet dials target through the node. A dial that stalls asks the tunnel for a new path and tries once more.
func dialTailnet(n *node, target string) (net.Conn, error) {
	host, port, _ := net.SplitHostPort(target)
	ip, err := resolve(n, host)
	if err != nil {
		return nil, err
	}
	address := net.JoinHostPort(ip.String(), port)
	ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
	c, err := n.srv.Dial(ctx, "tcp", address)
	cancel()
	if err == nil {
		return c, nil
	}
	remember("tailnode: dial %s stalled (%v); asking for a new path", target, err)
	Unstick()
	ctx, cancel = context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	return n.srv.Dial(ctx, "tcp", address)
}

// resolve turns a tailnet address or MagicDNS name into the device's tailnet address, from the node's own device
// list (never the phone's DNS).
func resolve(n *node, host string) (netip.Addr, error) {
	if ip, err := netip.ParseAddr(host); err == nil {
		if !tsaddr.IsTailscaleIP(ip) {
			return netip.Addr{}, fmt.Errorf("%s is not a tailnet address", host)
		}
		return ip, nil
	}
	name := strings.TrimSuffix(strings.ToLower(host), ".")
	if !strings.HasSuffix(name, ".ts.net") {
		return netip.Addr{}, fmt.Errorf("%s is not a tailnet name", host)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	st, err := n.lc.Status(ctx)
	if err != nil {
		return netip.Addr{}, err
	}
	if st.Self != nil && strings.EqualFold(strings.TrimSuffix(st.Self.DNSName, "."), name) && len(st.Self.TailscaleIPs) > 0 {
		return st.Self.TailscaleIPs[0], nil
	}
	for _, p := range st.Peer {
		if strings.EqualFold(strings.TrimSuffix(p.DNSName, "."), name) && len(p.TailscaleIPs) > 0 {
			return p.TailscaleIPs[0], nil
		}
	}
	return netip.Addr{}, fmt.Errorf("no device called %s on this tailnet", name)
}

func isTailnetHost(host string) bool {
	if ip, err := netip.ParseAddr(host); err == nil {
		return tsaddr.IsTailscaleIP(ip)
	}
	return strings.HasSuffix(strings.TrimSuffix(strings.ToLower(host), "."), ".ts.net")
}

func closeWrite(c net.Conn) {
	if cw, ok := c.(interface{ CloseWrite() error }); ok {
		cw.CloseWrite()
		return
	}
	c.Close()
}

// sealedStore is the node's state (ipn.StateStore) in one file, AES-256-GCM sealed: the whole map is rewritten on
// each change, which is rare (a login, a key rotation).
type sealedStore struct {
	mu   sync.Mutex
	path string
	aead cipher.AEAD
	data map[ipn.StateKey][]byte
}

func openSealedStore(path string, key []byte) (*sealedStore, error) {
	block, err := aes.NewCipher(key)
	if err != nil {
		return nil, err
	}
	aead, err := cipher.NewGCM(block)
	if err != nil {
		return nil, err
	}
	s := &sealedStore{path: path, aead: aead, data: map[ipn.StateKey][]byte{}}
	raw, err := os.ReadFile(path)
	switch {
	case errors.Is(err, os.ErrNotExist):
		return s, nil
	case err != nil:
		return nil, err
	}
	size := aead.NonceSize()
	if len(raw) < size {
		return nil, errors.New("tailnode: the state file is cut short")
	}
	plain, err := aead.Open(nil, raw[:size], raw[size:], []byte("luna-tailnet-state-v1"))
	if err != nil {
		return nil, errors.New("tailnode: the state file can't be opened with this key")
	}
	if err := json.Unmarshal(plain, &s.data); err != nil {
		return nil, err
	}
	return s, nil
}

func (s *sealedStore) ReadState(id ipn.StateKey) ([]byte, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	v, ok := s.data[id]
	if !ok {
		return nil, ipn.ErrStateNotExist
	}
	return append([]byte(nil), v...), nil
}

func (s *sealedStore) WriteState(id ipn.StateKey, bs []byte) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	if bs == nil {
		delete(s.data, id)
	} else {
		s.data[id] = append([]byte(nil), bs...)
	}
	plain, err := json.Marshal(s.data)
	if err != nil {
		return err
	}
	nonce := make([]byte, s.aead.NonceSize())
	if _, err := rand.Read(nonce); err != nil {
		return err
	}
	sealed := s.aead.Seal(nonce, nonce, plain, []byte("luna-tailnet-state-v1"))
	tmp := s.path + ".tmp"
	if err := os.WriteFile(tmp, sealed, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, s.path)
}

// The node's log: kept in memory for the app's diagnostics, never uploaded.
const keepLines = 1000

var (
	logMu sync.Mutex
	lines []string
)

func remember(format string, args ...any) {
	line := time.Now().Format("15:04:05 ") + strings.TrimRight(fmt.Sprintf(format, args...), "\n")
	logMu.Lock()
	lines = append(lines, line)
	if len(lines) > keepLines {
		lines = append([]string(nil), lines[len(lines)-keepLines:]...)
	}
	logMu.Unlock()
}

// Log is the node's recent log, oldest line first.
func Log() string {
	logMu.Lock()
	defer logMu.Unlock()
	return strings.Join(lines, "\n")
}

// caught turns a panic in a call from Kotlin into its error, so a bug here doesn't take the app down.
func caught(err *error) {
	if r := recover(); r != nil {
		remember("tailnode: panic: %v\n%s", r, debug.Stack())
		*err = fmt.Errorf("tailnode: %v", r)
	}
}

func caughtJSON(out *string) {
	if r := recover(); r != nil {
		remember("tailnode: panic: %v\n%s", r, debug.Stack())
		*out = toJSON(snapshot{State: "Error", Error: fmt.Sprint(r)})
	}
}

func toJSON(v any) string {
	b, err := json.Marshal(v)
	if err != nil {
		return `{"state":"Error","error":"json"}`
	}
	return string(b)
}
