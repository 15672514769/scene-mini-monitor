#!/system/bin/sh
# Scene 迷你监视器 root 保活守护脚本
# 由 Scene 写入 /data/local/tmp/scene_keeper.sh 并由 root 启动；悬浮窗关闭后自动退出。
# 开销控制：循环内只用 shell 内建 read + 1 次 pidof + sleep，不反复拉起 am/cmd 等 Java 进程。
PKG=com.omarea.vtools
PIDF=/data/local/tmp/scene_keeper.pid
DATA=/data/data/$PKG/files
FLAG=$DATA/scene_keepalive_on

# 单实例：已有守护在跑则直接退出
if [ -f "$PIDF" ]; then
  OLD=
  read OLD < "$PIDF" 2>/dev/null
  if [ -n "$OLD" ] && [ -d "/proc/$OLD" ] && grep -q scene_keeper "/proc/$OLD/cmdline" 2>/dev/null; then
    exit 0
  fi
fi
echo $$ > "$PIDF" 2>/dev/null

# 守护脚本自身也不可被 LMK 回收
echo -1000 > /proc/$$/oom_score_adj 2>/dev/null

harden() {
  cmd deviceidle whitelist +$PKG >/dev/null 2>&1
  cmd appops set $PKG RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1
  cmd appops set $PKG START_ACTIVITIES_FROM_BACKGROUND allow >/dev/null 2>&1
  am set-inactive $PKG false >/dev/null 2>&1
  am set-standby-bucket $PKG active >/dev/null 2>&1
}

harden
N=0
while true; do
  # 悬浮窗已关闭 (flag=0) -> 退出守护，不占后台资源
  ON=
  read ON < "$FLAG" 2>/dev/null
  if [ "$ON" = "0" ]; then
    break
  fi

  PIDS=$(pidof $PKG 2>/dev/null)
  if [ -z "$PIDS" ]; then
    # 进程被系统/游戏清理掉了：立刻通过前台服务拉起（KeepAliveService 会恢复悬浮窗）
    am start-foreground-service -n $PKG/com.omarea.vtools.services.KeepAliveService >/dev/null 2>&1
    sleep 1
    continue
  fi

  # 持续钉住 oom_score_adj=-1000（AMS 重算 adj 会覆盖），并恢复被冻结(SIGSTOP)的进程
  for p in $PIDS; do
    A=
    read A < /proc/$p/oom_score_adj 2>/dev/null
    if [ -n "$A" ] && [ "$A" != "-1000" ]; then
      echo -1000 > /proc/$p/oom_score_adj 2>/dev/null
    fi
    P=
    C=
    S=
    read P C S REST < /proc/$p/stat 2>/dev/null
    if [ "$S" = "T" ] || [ "$S" = "t" ]; then
      kill -CONT $p 2>/dev/null
    fi
  done

  N=$((N+1))
  # 白名单/待机桶等系统状态偶尔会被重置，30 分钟复检一次即可（避免频繁启停 am 进程耗电）
  if [ $((N % 1800)) -eq 0 ]; then
    harden
  fi

  # 亮屏 1s 一轮，息屏 4s 一轮，降低待机唤醒
  SC=
  read SC < "$DATA/scene_screen_on" 2>/dev/null
  if [ "$SC" = "0" ]; then
    sleep 4
  else
    sleep 1
  fi
done
rm -f "$PIDF" 2>/dev/null
