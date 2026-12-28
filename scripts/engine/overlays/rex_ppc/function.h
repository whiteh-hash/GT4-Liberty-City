#pragma once
// Build-completion overlay (NOT part of upstream LibertyDroid): minimal rex/ppc/function.h.
// The compiled tree only uses REX_HOOK_RAW (which expands REX_FUNC, referenced by
// rex/hook.h but never defined in the public repo) and the registrar type; the arg-
// translating HostToGuestFunction has no compiled consumers, so a registrar no-op
// plus the REX_FUNC mapping suffices. If a future change instantiates REX_HOOK, port
// the real translator from the runtime's kernel/function.h.
//
// rex/hook.h instantiate ImportFunction<R(Args...)> con retornos float/double y lee
// is_precise_v<R> sin calificar (hook.h:135/169). El runtime define esa plantilla
// variable GLOBAL en runtime/kernel/function.h:17-18, pero no toda unidad que incluye
// <rex/hook.h> incluye antes esa cabecera (CI: gta4_lzx_hooks.cpp, gta4_task_pool_trace.cpp
// -> "use of undeclared identifier 'is_precise_v'"). Se define aqui en el MISMO namespace
// que ImportFunction (rex::ppc): la busqueda no calificada la encuentra y no choca con la
// global del runtime (ambito distinto, misma formula).
#include "context.h"
#include <rex/types.h>
#include <type_traits>
#define REX_FUNC(x) PPC_FUNC(x)
namespace rex::ppc {
template <typename T>
static constexpr bool is_precise_v = std::is_same_v<T, float> || std::is_same_v<T, double>;
}  // namespace rex::ppc
namespace rex::ppc::detail {
class PPCFuncRegistrar {
 public:
  PPCFuncRegistrar(const char*, PPCFunc*) {}
};
}  // namespace rex::ppc::detail
