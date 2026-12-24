package cliutil

import (
	"os"
	"path/filepath"
	"reflect"
	"testing"
)

func TestInstallTermuxPackagesWithPkg(t *testing.T) {
	prefix := t.TempDir()
	binDir := filepath.Join(prefix, "bin")
	if err := os.MkdirAll(binDir, 0o755); err != nil {
		t.Fatal(err)
	}
	pkg := filepath.Join(binDir, "pkg")
	if err := os.WriteFile(pkg, []byte("#!/bin/sh\n"), 0o755); err != nil {
		t.Fatal(err)
	}

	var calls [][]string
	err := InstallTermuxPackages(prefix, func(bin string, args ...string) error {
		calls = append(calls, append([]string{bin}, args...))
		return nil
	}, "openssl", "codex")
	if err != nil {
		t.Fatal(err)
	}
	want := [][]string{{
		pkg, "install", "-y",
		"-o", "Dpkg::Options::=--force-confdef",
		"-o", "Dpkg::Options::=--force-confold",
		"openssl", "codex",
	}}
	if !reflect.DeepEqual(calls, want) {
		t.Fatalf("got calls %v, want %v", calls, want)
	}
}
