package main

/*
#include <stdlib.h>
*/
import "C"

import (
	"io"
	"net"
	"net/netip"
	"os"
	"strings"
	"sync"
	"unsafe"

	"github.com/metacubex/mihomo/config"
	"github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/hub"
	LC "github.com/metacubex/mihomo/listener/config"
	"github.com/metacubex/mihomo/listener/sing_tun"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
)

var (
	mu       sync.Mutex
	tunRef   *sing_tun.Listener
	tunChain io.Closer
)

func setErr(out **C.char, err error) {
	if out != nil && err != nil {
		*out = C.CString(err.Error())
	}
}

//export coreVersion
func coreVersion() *C.char {
	return C.CString("mihomo-1.19.35")
}

//export coreInit
func coreInit(home, versionName, configYaml *C.char, errOut **C.char) C.int {
	mu.Lock()
	defer mu.Unlock()
	if errOut != nil {
		*errOut = nil
	}
	stopTunLocked()
	h := C.GoString(home)
	if err := os.MkdirAll(h, 0700); err != nil {
		setErr(errOut, err)
		return -1
	}
	constant.SetHomeDir(h)
	constant.Version = "1.19.35"
	_ = versionName
	raw, err := config.UnmarshalRawConfig([]byte(C.GoString(configYaml)))
	if err != nil {
		setErr(errOut, err)
		return -2
	}
	cfg, err := config.ParseRawConfig(raw)
	if err != nil {
		setErr(errOut, err)
		return -3
	}
	hub.ApplyConfig(cfg)
	log.SetLevel(log.WARNING)
	return 0
}

func stopTunLocked() {
	if tunRef != nil {
		_ = tunRef.Close()
		tunRef = nil
		tunChain = nil
	}
}

//export coreStartTun
func coreStartTun(fd C.int, stack, gateway, portal, dns, device *C.char, errOut **C.char) C.int {
	mu.Lock()
	defer mu.Unlock()
	if errOut != nil {
		*errOut = nil
	}
	stopTunLocked()

	tunStack, ok := constant.StackTypeMapping[strings.ToLower(C.GoString(stack))]
	if !ok {
		tunStack = constant.TunSystem
	}

	var prefix4, prefix6 []netip.Prefix
	for _, s := range strings.Split(C.GoString(gateway), ",") {
		s = strings.TrimSpace(s)
		if s == "" {
			continue
		}
		p, err := netip.ParsePrefix(s)
		if err != nil {
			setErr(errOut, err)
			return -1
		}
		if p.Addr().Is4() {
			prefix4 = append(prefix4, p)
		} else {
			prefix6 = append(prefix6, p)
		}
	}

	var dnsHijack []string
	for _, s := range strings.Split(C.GoString(dns), ",") {
		s = strings.TrimSpace(s)
		if s == "" {
			continue
		}
		dnsHijack = append(dnsHijack, net.JoinHostPort(s, "53"))
	}

	options := LC.Tun{
		Enable:              true,
		Device:              C.GoString(device),
		Stack:               tunStack,
		DNSHijack:           dnsHijack,
		AutoRoute:           false,
		AutoDetectInterface: false,
		Inet4Address:        prefix4,
		Inet6Address:        prefix6,
		MTU:                 9000,
		FileDescriptor:      int(fd),
	}
	listener, err := sing_tun.New(options, tunnel.Tunnel)
	if err != nil {
		setErr(errOut, err)
		return -2
	}
	tunRef = listener
	return 0
}

//export coreStopTun
func coreStopTun() C.int {
	mu.Lock()
	defer mu.Unlock()
	stopTunLocked()
	return 0
}

//export coreStop
func coreStop() C.int {
	mu.Lock()
	defer mu.Unlock()
	stopTunLocked()
	return 0
}

//export coreFree
func coreFree(p *C.char) {
	if p != nil {
		C.free(unsafe.Pointer(p))
	}
}

func main() {}
