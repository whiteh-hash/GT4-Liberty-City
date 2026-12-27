#pragma once
// Build-completion overlay (NOT part of upstream LibertyDroid): minimal rex/ppc/function.h.
// The compiled tree only uses REX_HOOK_RAW (which expands REX_FUNC, referenced by
// rex/hook.h but never defined in the public repo) and the registrar type; the arg-
// translating HostToGuestFunction has no compiled consumers, so a registrar no-op
// plus the REX_FUNC mapping suffices. If a future change instantiates REX_HOOK, port
// the real translator from the runtime's kernel/function.h.
#include "context.h"
#include <rex/types.h>
#define REX_FUNC(x) PPC_FUNC(x)
namespace rex::ppc::detail {
class PPCFuncRegistrar {
 public:
  PPCFuncRegistrar(const char*, PPCFunc*) {}
};
}  // namespace rex::ppc::detail
