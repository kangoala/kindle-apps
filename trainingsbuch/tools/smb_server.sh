#!/bin/bash
# Test-Freigabe wie auf einer WD My Cloud: \\<Rechner>:4455\Training, Benutzer tester / geheim1
set -x
sudo apt-get update -qq > /dev/null; sudo apt-get install -y -qq samba smbclient > /dev/null
sudo systemctl stop smbd nmbd 2>/dev/null || true
sudo useradd -M tester || true
mkdir -p smbroot/Training && chmod -R 777 smbroot
sudo mkdir -p /tmp/tsmb/lock /tmp/tsmb/state /tmp/tsmb/cache /tmp/tsmb/priv /tmp/tsmb/ncalrpc /run/samba
cat > smb.conf <<CONF
[global]
  workgroup = WORKGROUP
  server min protocol = SMB2_02
  map to guest = never
  smb ports = 4455
  log file = /tmp/tsmb/smbd.log
  pid directory = /tmp/tsmb
  lock directory = /tmp/tsmb/lock
  state directory = /tmp/tsmb/state
  cache directory = /tmp/tsmb/cache
  private dir = /tmp/tsmb/priv
  ncalrpc dir = /tmp/tsmb/ncalrpc
[Training]
  path = $PWD/smbroot/Training
  read only = no
  valid users = tester
  force user = $(whoami)
CONF
printf 'geheim1\ngeheim1\n' | sudo smbpasswd -c "$PWD/smb.conf" -s -a tester
sudo smbd -s "$PWD/smb.conf" -D < /dev/null > /dev/null 2>&1
sleep 3
ss -ltn | grep 4455
smbclient -p 4455 //127.0.0.1/Training -U tester%geheim1 -c ls 2>&1 | tail -3 || true
